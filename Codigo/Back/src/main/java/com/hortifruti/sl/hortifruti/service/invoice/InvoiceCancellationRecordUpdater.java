package com.hortifruti.sl.hortifruti.service.invoice;

import com.hortifruti.sl.hortifruti.model.invoice.AnnulmentStatus;
import com.hortifruti.sl.hortifruti.repository.invoice.FiscalNoteAnnulmentRepository;
import com.hortifruti.sl.hortifruti.service.purchase.combinedscore.CombinedScoreService;
import com.hortifruti.sl.hortifruti.util.LogSanitizer;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * Atualiza CombinedScore/XML local após um cancelamento de NF-e CONFIRMADO (pela Focus NFe/SEFAZ).
 * Extraído de {@link InvoiceCancelService} para ser compartilhado com {@link
 * FiscalNoteCancellationPoller} sem criar dependência circular entre os dois (o service dispara o
 * poller, então nenhum dos dois pode depender do outro).
 */
@Component
@RequiredArgsConstructor
@Slf4j
class InvoiceCancellationRecordUpdater {

  private final CombinedScoreService combinedScoreService;
  private final FiscalNoteXmlStorageService fiscalNoteXmlStorageService;
  private final FiscalNoteAnnulmentRepository annulmentRepository;

  /**
   * Best-effort: usado também pelo cancelamento manual/avulso, quando pode não existir nenhum
   * registro local vinculado à ref informada — nesse caso a NF já foi cancelada de fato na Focus
   * NFe e isso não deve ser reportado como falha.
   *
   * <p>Cada passo roda na própria transação (o chamador não mantém transação aberta): uma falha em
   * um deles não envenena os demais. O retorno diz se TODOS foram aplicados — {@code false} indica
   * que a conciliação precisa repetir (todos os passos são idempotentes).
   */
  boolean updateLocalRecordsBestEffort(String ref) {
    boolean allApplied = true;
    try {
      if (combinedScoreService.findByInvoiceRef(ref).isEmpty()) {
        log.info(
            "NF-e {} cancelada na Focus NFe sem CombinedScore local correspondente (cancelamento"
                + " avulso).",
            LogSanitizer.safe(ref));
      } else {
        combinedScoreService.updateStatusAfterInvoiceCancellation(ref);
      }
    } catch (Exception e) {
      allApplied = false;
      log.warn(
          "NF-e {} cancelada na Focus NFe, mas falhou ao atualizar o registro local"
              + " correspondente.",
          ref,
          e);
    }
    // Se a nota cancelada for uma NF-e de anulação, libera a nota original para nova anulação.
    try {
      annulmentRepository
          .findByAnnulmentRef(ref)
          .ifPresent(
              annulment -> {
                annulment.applyStatus(AnnulmentStatus.CANCELLED);
                annulmentRepository.save(annulment);
              });
    } catch (Exception e) {
      allApplied = false;
      log.warn("Não foi possível marcar a anulação {} como cancelada.", ref, e);
    }
    try {
      fiscalNoteXmlStorageService.cancelXmlFileAfterCommit(ref);
    } catch (Exception e) {
      allApplied = false;
      log.warn("Não foi possível marcar o XML armazenado da NF-e {} como cancelado.", ref, e);
    }
    return allApplied;
  }
}
