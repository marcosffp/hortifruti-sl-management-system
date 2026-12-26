package com.hortifruti.sl.hortifruti.service.billet;

import com.hortifruti.sl.hortifruti.dto.billet.BilletResponse;
import com.hortifruti.sl.hortifruti.model.operation.ExternalOperation;
import com.hortifruti.sl.hortifruti.model.operation.ExternalOperationType;
import com.hortifruti.sl.hortifruti.service.operation.ExternalOperationReconciler;
import com.hortifruti.sl.hortifruti.service.operation.ExternalOperationService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * Conciliação de baixas de boleto: consulta a situação do boleto no Sicoob (por nosso número) e
 * decide por fatos. Nunca repete a baixa.
 *
 * <ul>
 *   <li>Baixado/cancelado ⇒ aplica o efeito local (idempotente) e fecha {@code SUCCEEDED}.
 *   <li>Liquidado/pago ⇒ a baixa NÃO ocorreu ({@code FAILED}); o status local PAGO é corrigido pelo
 *       {@code SicoobOpenBilletReconciler} ao listar.
 *   <li>Em aberto ⇒ {@code FAILED} (baixa não efetivada).
 *   <li>Consulta falhou ⇒ só registra a tentativa.
 * </ul>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class BilletCancelReconciler implements ExternalOperationReconciler {

  private final BilletQuery billetQuery;
  private final BilletCancel billetCancel;
  private final ExternalOperationService operations;

  @Override
  public ExternalOperationType type() {
    return ExternalOperationType.BILLET_CANCEL;
  }

  @Override
  public void reconcile(ExternalOperation operation) {
    BilletResponse billet;
    try {
      billet = billetQuery.getBilletByOurNumber(operation.getExternalRef());
    } catch (Exception e) {
      operations.recordReconciliationAttempt(
          operation.getId(), "Consulta ao Sicoob falhou: " + e.getMessage());
      return;
    }

    String situacao = billet.situacaoBoleto() == null ? "" : billet.situacaoBoleto().toLowerCase();
    if (situacao.contains("liquidado") || situacao.contains("pago")) {
      operations.markFailed(
          operation.getId(), "Conciliação: boleto liquidado no Sicoob — baixa não ocorreu");
    } else if (situacao.contains("baixado") || situacao.contains("cancelado")) {
      if (billetCancel.applyLocalCancellation(
          operation.getCombinedScoreId(), operation.getExternalRef())) {
        operations.markSucceeded(operation.getId());
        log.warn(
            "[BilletCancelReconciliation] Boleto {} confirmado como baixado no Sicoob e baixa"
                + " aplicada localmente pela conciliação",
            operation.getExternalRef());
      } else {
        operations.recordReconciliationAttempt(
            operation.getId(), "Baixado no Sicoob; atualização local ainda incompleta");
      }
    } else {
      operations.markFailed(
          operation.getId(),
          "Conciliação: boleto segue '"
              + billet.situacaoBoleto()
              + "' no Sicoob — baixa não efetivada");
    }
  }
}
