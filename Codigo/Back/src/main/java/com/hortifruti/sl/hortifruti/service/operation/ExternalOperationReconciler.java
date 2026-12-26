package com.hortifruti.sl.hortifruti.service.operation;

import com.hortifruti.sl.hortifruti.model.operation.ExternalOperation;
import com.hortifruti.sl.hortifruti.model.operation.ExternalOperationType;

/**
 * Conciliação de um tipo de {@link ExternalOperation}: consulta o sistema externo pela chave de
 * correlação e conclui a operação. Implementações devem ser idempotentes e jamais repetir a ação
 * externa original — só consultar.
 */
public interface ExternalOperationReconciler {

  ExternalOperationType type();

  /**
   * Conclui a operação quando o desfecho for conhecido; caso contrário apenas registra a tentativa
   * (via {@link ExternalOperationService#recordReconciliationAttempt}) e deixa a operação aberta.
   */
  void reconcile(ExternalOperation operation);
}
