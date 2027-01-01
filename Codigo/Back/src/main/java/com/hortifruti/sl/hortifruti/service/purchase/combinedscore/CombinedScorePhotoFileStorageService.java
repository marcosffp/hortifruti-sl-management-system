package com.hortifruti.sl.hortifruti.service.purchase.combinedscore;

import com.hortifruti.sl.hortifruti.exception.storage.StorageNotFoundException;
import com.hortifruti.sl.hortifruti.model.FileStatus;
import com.hortifruti.sl.hortifruti.model.purchase.CombinedScorePhotoFile;
import com.hortifruti.sl.hortifruti.repository.purchase.CombinedScorePhotoFileRepository;
import com.hortifruti.sl.hortifruti.service.storage.R2StorageService;
import com.hortifruti.sl.hortifruti.service.storage.StorageKeyGenerator;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Mesmo padrão de {@link BilletFileStorageService}, para o PDF de fotos do agrupamento.
 *
 * <p>Etapa 2.6: estes métodos são chamados DEPOIS do commit de outra transação ({@code
 * CombinedScorePhotoService#...AfterCommit}), momento em que um {@code save} comum ainda
 * "participa" da transação já commitada e NUNCA é gravado (comprovado em MySQL real: o upload ao R2
 * acontecia mas a linha do PDF não era persistida, então toda leitura regenerava o PDF). Por isso
 * cada gravação roda numa transação PRÓPRIA ({@code REQUIRES_NEW}), curta e sem R2 dentro.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CombinedScorePhotoFileStorageService {

  private final R2StorageService r2StorageService;
  private final CombinedScorePhotoFileRepository combinedScorePhotoFileRepository;
  private final PlatformTransactionManager transactionManager;

  @Value("${r2.environment}")
  private String environment;

  /**
   * Envia o PDF de fotos para o R2 e registra a chave. Idempotente: se já existe um arquivo ATIVO
   * para este combinedScoreId, reaproveita em vez de duplicar.
   */
  public CombinedScorePhotoFile savePhotoFile(Long combinedScoreId, byte[] pdfBytes) {
    var existing =
        combinedScorePhotoFileRepository.findByCombinedScoreIdAndStatus(
            combinedScoreId, FileStatus.ACTIVE);
    if (existing.isPresent()) {
      log.info(
          "[CombinedScorePhotoFileStorage] combinedScoreId={} já possui PDF de fotos ativo"
              + " (key={}), reaproveitando",
          combinedScoreId,
          existing.get().getObjectKey());
      return existing.get();
    }

    String key =
        StorageKeyGenerator.generate(
            "fotos-agrupamento", environment, String.valueOf(combinedScoreId), "pdf");
    // Upload ao R2 SEM transação aberta (AUD-010); só o registro da chave é gravado em seguida.
    r2StorageService.upload(pdfBytes, key, "application/pdf");

    CombinedScorePhotoFile photoFile =
        CombinedScorePhotoFile.builder().combinedScoreId(combinedScoreId).objectKey(key).build();
    return inNewTransaction(() -> combinedScorePhotoFileRepository.save(photoFile));
  }

  /**
   * Substitui o PDF de fotos ativo por um novo — usado quando as compras do agrupamento mudam (ver
   * {@code CombinedScoreRecalculationService}). O registro anterior é marcado como CANCELLED e o
   * objeto no R2 é mantido (nada de foto é apagado); o novo arquivo ganha uma chave própria.
   */
  public CombinedScorePhotoFile replacePhotoFile(Long combinedScoreId, byte[] pdfBytes) {
    String key =
        StorageKeyGenerator.generate(
            "fotos-agrupamento",
            environment,
            combinedScoreId + "_" + System.currentTimeMillis(),
            "pdf");
    // Sobe o novo PDF ANTES de desativar o antigo: se o R2 falhar, o PDF anterior segue ativo
    // (antes
    // o antigo era desativado primeiro e uma falha deixava o agrupamento sem PDF).
    r2StorageService.upload(pdfBytes, key, "application/pdf");

    // Desativar o antigo e registrar o novo são UMA unidade atômica (antes eram duas transações).
    return inNewTransaction(
        () -> {
          deactivateInCurrentTransaction(combinedScoreId);
          return combinedScorePhotoFileRepository.save(
              CombinedScorePhotoFile.builder()
                  .combinedScoreId(combinedScoreId)
                  .objectKey(key)
                  .build());
        });
  }

  /**
   * Marca como CANCELLED o PDF de fotos ativo do agrupamento, se houver, sem apagar o objeto no R2.
   * Usado quando o agrupamento deixa de ter compras com foto, para que o PDF antigo (com fotos de
   * compras que saíram) não continue sendo servido.
   */
  public void deactivatePhotoFile(Long combinedScoreId) {
    inNewTransaction(
        () -> {
          deactivateInCurrentTransaction(combinedScoreId);
          return null;
        });
  }

  private void deactivateInCurrentTransaction(Long combinedScoreId) {
    combinedScorePhotoFileRepository
        .findByCombinedScoreIdAndStatus(combinedScoreId, FileStatus.ACTIVE)
        .ifPresent(
            existing -> {
              existing.setStatus(FileStatus.CANCELLED);
              combinedScorePhotoFileRepository.saveAndFlush(existing);
            });
  }

  /**
   * Baixa do R2 o PDF de fotos ativo associado ao combinedScoreId. Lança StorageNotFoundException
   * (404) se ainda não houver um gerado.
   */
  public byte[] getPhotoFileContent(Long combinedScoreId) {
    CombinedScorePhotoFile photoFile =
        combinedScorePhotoFileRepository
            .findByCombinedScoreIdAndStatus(combinedScoreId, FileStatus.ACTIVE)
            .orElseThrow(
                () ->
                    new StorageNotFoundException(
                        "Nenhum PDF de fotos foi encontrado para este agrupamento."));
    return r2StorageService.download(photoFile.getObjectKey());
  }

  private <T> T inNewTransaction(java.util.function.Supplier<T> work) {
    TransactionTemplate template = new TransactionTemplate(transactionManager);
    template.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    return template.execute(status -> work.get());
  }
}
