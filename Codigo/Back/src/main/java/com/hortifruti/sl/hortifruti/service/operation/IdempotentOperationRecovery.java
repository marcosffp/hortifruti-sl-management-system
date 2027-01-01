package com.hortifruti.sl.hortifruti.service.operation;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * Na inicialização, itens que ficaram em {@code PROCESSING} além do prazo (o processo anterior caiu
 * no meio de um envio) passam a {@code UNKNOWN}. Não há job agendado nem reenvio: a mesma regra
 * também é aplicada, sob demanda, a cada consulta/claim da operação.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class IdempotentOperationRecovery {

  private final IdempotentOperationService operations;

  @EventListener(ApplicationReadyEvent.class)
  public void recoverOnStartup() {
    try {
      operations.recoverAllStale();
    } catch (RuntimeException e) {
      // Não impede a aplicação de subir; a recuperação sob demanda cobre o mesmo caso.
      log.error("Falha na recuperação de operações interrompidas na inicialização", e);
    }
  }
}
