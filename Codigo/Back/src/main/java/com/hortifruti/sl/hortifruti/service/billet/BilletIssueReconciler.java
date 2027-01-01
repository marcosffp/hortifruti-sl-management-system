package com.hortifruti.sl.hortifruti.service.billet;

import com.hortifruti.sl.hortifruti.dto.billet.BilletResponse;
import com.hortifruti.sl.hortifruti.model.operation.ExternalOperation;
import com.hortifruti.sl.hortifruti.model.operation.ExternalOperationType;
import com.hortifruti.sl.hortifruti.model.purchase.CombinedScore;
import com.hortifruti.sl.hortifruti.service.operation.ExternalOperationReconciler;
import com.hortifruti.sl.hortifruti.service.operation.ExternalOperationService;
import com.hortifruti.sl.hortifruti.service.purchase.combinedscore.CombinedScoreService;
import java.time.LocalDate;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * Conciliação de emissões de boleto interrompidas. Só CONSULTA o Sicoob pelo "seuNumero" (a chave
 * de correlação registrada antes do POST): nunca reenvia a emissão.
 *
 * <ul>
 *   <li>Sicoob conhece o seuNumero → registra o boleto localmente (T2 idempotente).
 *   <li>Consulta bem-sucedida e seuNumero ausente → o boleto não foi criado: operação {@code
 *       FAILED}, nova emissão liberada.
 *   <li>Consulta falhou → registra a tentativa e mantém a operação aberta.
 * </ul>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class BilletIssueReconciler implements ExternalOperationReconciler {

  private final BilletQuery billetQuery;
  private final BilletService billetService;
  private final CombinedScoreService combinedScoreService;
  private final ExternalOperationService operations;

  @Override
  public ExternalOperationType type() {
    return ExternalOperationType.BILLET_ISSUE;
  }

  @Override
  public void reconcile(ExternalOperation operation) {
    CombinedScore score;
    try {
      score = combinedScoreService.findById(operation.getCombinedScoreId());
    } catch (Exception e) {
      operations.markFailed(operation.getId(), "Conciliação: agrupamento não existe mais");
      return;
    }

    BilletResponse found;
    try {
      found = billetQuery.findBySeuNumero(score.getClientId(), operation.getExternalRef());
    } catch (Exception e) {
      operations.recordReconciliationAttempt(
          operation.getId(), "Consulta ao Sicoob falhou: " + e.getMessage());
      return;
    }

    if (found == null) {
      operations.markFailed(
          operation.getId(),
          "Conciliação: o Sicoob não conhece o seuNumero — boleto não foi criado");
      return;
    }

    billetService.registerIssuedBillet(
        score.getId(),
        found.nossoNumero(),
        found.seuNumero(),
        dueDateToApply(score, found),
        operation.getId());
    log.warn(
        "[BilletReconciliation] Boleto seuNumero={} (nossoNumero={}) confirmado no Sicoob e"
            + " registrado no agrupamento {} pela conciliação",
        operation.getExternalRef(),
        found.nossoNumero(),
        score.getId());
  }

  /** Recupera o vencimento realmente emitido (pode ter sido escolhido pelo operador em T1). */
  private LocalDate dueDateToApply(CombinedScore score, BilletResponse found) {
    String raw = found.dataVencimento();
    if (raw == null || raw.length() < 10) {
      return null;
    }
    try {
      LocalDate issued = LocalDate.parse(raw.substring(0, 10));
      return issued.equals(score.getDueDate()) ? null : issued;
    } catch (Exception e) {
      return null;
    }
  }
}
