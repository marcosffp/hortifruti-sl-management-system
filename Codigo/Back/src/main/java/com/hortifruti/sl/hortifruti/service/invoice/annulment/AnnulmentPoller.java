package com.hortifruti.sl.hortifruti.service.invoice.annulment;

import com.hortifruti.sl.hortifruti.config.AsyncExecutorConfig;
import com.hortifruti.sl.hortifruti.model.invoice.AnnulmentStatus;
import com.hortifruti.sl.hortifruti.model.invoice.FiscalNoteAnnulment;
import com.hortifruti.sl.hortifruti.repository.invoice.FiscalNoteAnnulmentRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;

/**
 * Job assíncrono disparado após o envio da NF-e de anulação: consulta a Focus NFe até a Sefaz
 * autorizar ou rejeitar. Se estourar o tempo, a anulação continua PROCESSING e pode ser atualizada
 * pela consulta manual ({@code GET /invoices/annulments/{annulmentRef}}).
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class AnnulmentPoller {

  private static final int MAX_POLL_ATTEMPTS = 36;
  private static final long POLL_INTERVAL_MS = 10_000;

  private final AnnulmentStatusUpdater statusUpdater;
  private final FiscalNoteAnnulmentRepository repository;

  @Async(AsyncExecutorConfig.FISCAL)
  public void poll(String annulmentRef) {
    try {
      for (int attempt = 1; attempt <= MAX_POLL_ATTEMPTS; attempt++) {
        Thread.sleep(POLL_INTERVAL_MS);

        FiscalNoteAnnulment annulment = repository.findByAnnulmentRef(annulmentRef).orElse(null);
        if (annulment == null || annulment.getStatus() != AnnulmentStatus.PROCESSING) {
          return;
        }
        try {
          if (statusUpdater.refresh(annulment).getStatus() != AnnulmentStatus.PROCESSING) {
            return;
          }
        } catch (Exception e) {
          log.warn(
              "[Annulment] Falha ao consultar ref={} (tentativa {}): {}",
              annulmentRef,
              attempt,
              e.getMessage());
        }
      }
      log.error("[Annulment] Timeout: anulação ref={} ainda sem decisão da Sefaz", annulmentRef);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }
}
