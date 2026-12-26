package com.hortifruti.sl.hortifruti.service.purchase.combinedscore;

import com.hortifruti.sl.hortifruti.exception.storage.StorageNotFoundException;
import com.hortifruti.sl.hortifruti.model.purchase.Client;
import com.hortifruti.sl.hortifruti.model.purchase.CombinedScore;
import com.hortifruti.sl.hortifruti.model.purchase.Purchase;
import com.hortifruti.sl.hortifruti.repository.purchase.ClientRepository;
import com.hortifruti.sl.hortifruti.repository.purchase.CombinedScoreRepository;
import com.hortifruti.sl.hortifruti.repository.purchase.PurchaseRepository;
import com.hortifruti.sl.hortifruti.service.storage.R2StorageService;
import com.hortifruti.sl.hortifruti.util.LogSanitizer;
import java.io.IOException;
import java.text.Normalizer;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Gera e serve o PDF com as fotos de comprovante das compras de um agrupamento (uma foto por compra
 * que tenha {@link Purchase#getImagemR2Key()} preenchido — só acontece para clientes que exigem
 * comprovante, ver {@code Client#requiresPurchaseProof}).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CombinedScorePhotoService {

  private final PurchaseRepository purchaseRepository;
  private final R2StorageService r2StorageService;
  private final CombinedScorePhotoFileStorageService photoFileStorageService;
  private final PurchasePhotosPdfGenerator pdfGenerator;
  private final CombinedScoreRepository combinedScoreRepository;
  private final ClientRepository clientRepository;

  /**
   * Gera e armazena o PDF de fotos deste agrupamento, se houver ao menos uma compra com foto e
   * ainda não existir um PDF armazenado (idempotente, ver {@link
   * CombinedScorePhotoFileStorageService#savePhotoFile}). Best-effort: uma falha aqui não deve
   * impedir a criação do agrupamento em si — o PDF pode ser gerado sob demanda depois, ver {@link
   * #getStoredPhotosPdf}.
   */
  public void generatePhotosPdfIfNeeded(Long combinedScoreId) {
    List<Purchase> purchasesWithPhotos =
        purchaseRepository.findByCombinedScoreIdAndImagemR2KeyIsNotNull(combinedScoreId);
    if (purchasesWithPhotos.isEmpty()) {
      return;
    }

    try {
      List<byte[]> images =
          purchasesWithPhotos.stream()
              .map(purchase -> r2StorageService.download(purchase.getImagemR2Key()))
              .toList();
      byte[] pdfBytes = pdfGenerator.generate(images);
      photoFileStorageService.savePhotoFile(combinedScoreId, pdfBytes);
    } catch (IOException | RuntimeException e) {
      // RuntimeException inclui StorageException do R2: antes só IOException era capturada e uma
      // falha do R2 desfazia a criação do agrupamento inteiro (AUD-010).
      log.error(
          "[CombinedScorePhoto] Falha ao gerar PDF de fotos para combinedScoreId={}: {} — será"
              + " tentado novamente na próxima tentativa de download",
          LogSanitizer.safe(combinedScoreId),
          LogSanitizer.safe(e.getMessage()),
          e);
    }
  }

  /**
   * Refaz o PDF de fotos depois que as compras do agrupamento mudaram (recálculo): o PDF anterior é
   * desativado (o arquivo no R2 é mantido) e um novo é gerado com as fotos das compras vinculadas
   * agora. Se nenhuma compra vinculada tem foto, só desativa o anterior. Best-effort como {@link
   * #generatePhotosPdfIfNeeded}: se a geração falhar, o PDF antigo já foi desativado e o download
   * gera um novo sob demanda ({@link #getStoredPhotosPdf}).
   */
  public void regeneratePhotosPdf(Long combinedScoreId) {
    List<Purchase> purchasesWithPhotos =
        purchaseRepository.findByCombinedScoreIdAndImagemR2KeyIsNotNull(combinedScoreId);
    if (purchasesWithPhotos.isEmpty()) {
      photoFileStorageService.deactivatePhotoFile(combinedScoreId);
      return;
    }

    try {
      List<byte[]> images =
          purchasesWithPhotos.stream()
              .map(purchase -> r2StorageService.download(purchase.getImagemR2Key()))
              .toList();
      byte[] pdfBytes = pdfGenerator.generate(images);
      photoFileStorageService.replacePhotoFile(combinedScoreId, pdfBytes);
    } catch (IOException | RuntimeException e) {
      photoFileStorageService.deactivatePhotoFile(combinedScoreId);
      log.error(
          "[CombinedScorePhoto] Falha ao regerar PDF de fotos para combinedScoreId={}: {} — será"
              + " gerado sob demanda no próximo download",
          LogSanitizer.safe(combinedScoreId),
          LogSanitizer.safe(e.getMessage()),
          e);
    }
  }

  /**
   * Gera o PDF só DEPOIS do commit da transação corrente (AUD-010): download das fotos e upload ao
   * R2 não podem segurar conexão/locks da transação de criação, e a falha deles nunca pode
   * desfazê-la. Sem transação ativa, executa na hora. Nunca propaga exceção.
   */
  public void generatePhotosPdfIfNeededAfterCommit(Long combinedScoreId) {
    runAfterCommit(() -> generatePhotosPdfIfNeeded(combinedScoreId));
  }

  /** Igual a {@link #generatePhotosPdfIfNeededAfterCommit}, para o recálculo. */
  public void regeneratePhotosPdfAfterCommit(Long combinedScoreId) {
    runAfterCommit(() -> regeneratePhotosPdf(combinedScoreId));
  }

  private void runAfterCommit(Runnable work) {
    Runnable safe =
        () -> {
          try {
            work.run();
          } catch (Exception e) {
            log.error(
                "[CombinedScorePhoto] Falha no PDF de fotos pós-commit: {}", e.getMessage(), e);
          }
        };
    if (TransactionSynchronizationManager.isSynchronizationActive()) {
      TransactionSynchronizationManager.registerSynchronization(
          new TransactionSynchronization() {
            @Override
            public void afterCommit() {
              safe.run();
            }
          });
    } else {
      safe.run();
    }
  }

  /**
   * Baixa o PDF de fotos já armazenado. Se ainda não existir (ex: agrupamento criado antes desta
   * funcionalidade existir, ou geração anterior falhou), tenta gerar na hora antes de desistir.
   */
  public StoredPhotosPdf getStoredPhotosPdf(Long combinedScoreId) {
    byte[] pdfBytes;
    try {
      pdfBytes = photoFileStorageService.getPhotoFileContent(combinedScoreId);
    } catch (StorageNotFoundException e) {
      generatePhotosPdfIfNeeded(combinedScoreId);
      pdfBytes = photoFileStorageService.getPhotoFileContent(combinedScoreId);
    }

    return new StoredPhotosPdf(pdfBytes, buildFileName(combinedScoreId));
  }

  /**
   * PDF de fotos pronto para entrega: o conteúdo e o nome sugerido do arquivo. Como o corpo vai ser
   * montado (cabeçalhos, tipo de mídia) é decisão da camada web, não do serviço.
   */
  public record StoredPhotosPdf(byte[] content, String fileName) {}

  private String buildFileName(Long combinedScoreId) {
    String clientName =
        combinedScoreRepository
            .findById(combinedScoreId)
            .map(CombinedScore::getClientId)
            .flatMap(clientRepository::findById)
            .map(Client::getClientName)
            .orElse(null);

    if (clientName == null || clientName.isBlank()) {
      return "NOTINHAS_" + combinedScoreId + ".pdf";
    }
    return "NOTINHAS_" + toFileNameSafe(firstName(clientName)) + ".pdf";
  }

  private String firstName(String value) {
    return value.trim().split("\\s+")[0];
  }

  private String toFileNameSafe(String value) {
    String withoutAccents =
        Normalizer.normalize(value, Normalizer.Form.NFD).replaceAll("\\p{M}", "");
    String sanitized = withoutAccents.toUpperCase().replaceAll("[^A-Z0-9]+", "_");
    return sanitized.replaceAll("^_+|_+$", "");
  }
}
