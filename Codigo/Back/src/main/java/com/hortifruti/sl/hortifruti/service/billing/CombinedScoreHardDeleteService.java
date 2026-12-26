package com.hortifruti.sl.hortifruti.service.billing;

import com.hortifruti.sl.hortifruti.exception.purchase.CombinedScoreException;
import com.hortifruti.sl.hortifruti.model.purchase.CombinedScore;
import com.hortifruti.sl.hortifruti.model.purchase.CombinedScorePhotoFile;
import com.hortifruti.sl.hortifruti.model.purchase.Status;
import com.hortifruti.sl.hortifruti.repository.purchase.CombinedScorePhotoFileRepository;
import com.hortifruti.sl.hortifruti.repository.purchase.CombinedScoreRepository;
import com.hortifruti.sl.hortifruti.repository.purchase.PurchaseRepository;
import com.hortifruti.sl.hortifruti.service.billet.BilletFileStorageService;
import com.hortifruti.sl.hortifruti.service.purchase.combinedscore.CombinedScoreService;
import com.hortifruti.sl.hortifruti.service.storage.R2StorageService;
import java.util.List;
import lombok.AllArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Apaga localmente o que resta de um agrupamento (CombinedScore) já sem NF-e/boleto ativos.
 * Extraído de {@link CombinedScoreCancellationService} para uma classe própria: {@code
 * hardDeleteLocally} precisa de {@code @Transactional} real (a query de desvínculo das compras é um
 * bulk update, que exige transação ativa), e chamar um método {@code @Transactional} a partir de
 * outro método do mesmo bean (self-invocation) não passa pelo proxy do Spring — a anotação seria
 * silenciosamente ignorada.
 */
@Slf4j
@Service
@AllArgsConstructor
public class CombinedScoreHardDeleteService {

  private final CombinedScoreService combinedScoreService;
  private final CombinedScoreRepository combinedScoreRepository;
  private final BilletFileStorageService billetFileStorageService;
  private final CombinedScorePhotoFileRepository photoFileRepository;
  private final PurchaseRepository purchaseRepository;
  private final R2StorageService r2StorageService;

  /**
   * Indica se o agrupamento já teve boleto ou NF em algum momento, mesmo já cancelados. Erra para o
   * lado seguro: qualquer sinal conta (referência da NF, número do boleto, arquivo de boleto ou as
   * flags). O cancelamento zera {@code hasInvoice}/{@code hasBillet} mas preserva {@code
   * invoiceRef} e os números do boleto, por isso as flags sozinhas não bastam.
   */
  public boolean hadDocument(CombinedScore combinedScore) {
    return combinedScore.isHasInvoice()
        || combinedScore.isHasBillet()
        || hasText(combinedScore.getInvoiceRef())
        || hasText(combinedScore.getOurNumberSicoob())
        || hasText(combinedScore.getYourNumber())
        || billetFileStorageService.hasAnyFile(combinedScore.getId());
  }

  private static boolean hasText(String value) {
    return value != null && !value.isBlank();
  }

  /**
   * Cancelamento lógico: o agrupamento teve boleto/NF, então a linha, os arquivos e o vínculo das
   * compras permanecem (as compras ficam presas e não podem ser refaturadas por acidente — evita
   * cobrança em duplicidade). Só marca {@code CANCELADO}, depois de os documentos externos terem
   * sido cancelados.
   */
  @Transactional
  public void cancelLogically(Long id) {
    CombinedScore combinedScore = combinedScoreService.findByIdForUpdate(id);

    if (combinedScore.getStatus() == Status.PAGO) {
      throw new CombinedScoreException(
          "Não é possível cancelar: o pagamento deste agrupamento já foi confirmado.");
    }
    if (combinedScore.isHasInvoice() || combinedScore.isHasBillet()) {
      throw new CombinedScoreException(
          "Não é possível cancelar o agrupamento: ainda há nota fiscal ou boleto ativos"
              + " vinculados a ele.");
    }

    combinedScore.cancelar("Agrupamento cancelado (com documento emitido)");
    combinedScoreRepository.save(combinedScore);
  }

  @Transactional
  public void hardDeleteLocally(Long id) {
    CombinedScore combinedScore = combinedScoreService.findByIdForUpdate(id);

    if (combinedScore.getStatus() == Status.PAGO) {
      throw new CombinedScoreException(
          "Não é possível cancelar: o pagamento deste agrupamento já foi confirmado.");
    }
    if (combinedScore.isHasInvoice() || combinedScore.isHasBillet()) {
      throw new CombinedScoreException(
          "Não é possível excluir o agrupamento: ainda há nota fiscal ou boleto ativos"
              + " vinculados a ele.");
    }

    billetFileStorageService.deleteAllFiles(id);
    deletePhotoFiles(id);

    // O XML e o DANFE da NF (inclusive cancelada) NUNCA são apagados aqui: continuam sendo
    // documento fiscal. A linha em fiscal_note_xml_storage e os objetos no R2 permanecem, ligados
    // ao agrupamento apenas pelo texto de `ref`, e sobrevivem à exclusão do agrupamento.

    // Desvincula as compras de origem antes de apagar o agrupamento — combinedScoreId não é uma
    // FK real (ver convenção do projeto), então sem isso essas compras ficariam com o campo
    // apontando pra um ID que não existe mais, sem nenhuma forma de saber depois que estão livres
    // pra um novo agrupamento (ver PurchaseRepository#clearCombinedScoreId). As compras em si NUNCA
    // são apagadas aqui — só o vínculo com o agrupamento.
    purchaseRepository.clearCombinedScoreId(id);

    combinedScoreRepository.delete(combinedScore);
  }

  /**
   * O PDF de fotos é derivado das fotos das compras (que permanecem) e não tem FK: se não for
   * removido aqui, linha e objeto no R2 ficam órfãos (foi assim que surgiram os 6 órfãos de {@code
   * combined_score_photo_files}).
   */
  private void deletePhotoFiles(Long combinedScoreId) {
    List<CombinedScorePhotoFile> files = photoFileRepository.findByCombinedScoreId(combinedScoreId);
    for (CombinedScorePhotoFile file : files) {
      deleteR2Quietly(file.getObjectKey());
    }
    photoFileRepository.deleteAll(files);
  }

  /**
   * Remove um objeto do R2 sem falhar a transação de hard-delete inteira: um objeto órfão no
   * bucket, que requer limpeza manual, é bem menos grave que travar o cancelamento do agrupamento
   * por uma falha transitória de armazenamento.
   */
  private void deleteR2Quietly(String key) {
    if (key == null || key.isBlank()) {
      return;
    }
    try {
      r2StorageService.delete(key);
    } catch (Exception e) {
      log.error(
          "[CombinedScoreCancellation] Falha ao remover arquivo do R2 (key={}) — requer limpeza"
              + " manual no bucket",
          key,
          e);
    }
  }
}
