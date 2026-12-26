package com.hortifruti.sl.hortifruti.service.invoice;

import com.fasterxml.jackson.databind.JsonNode;
import com.hortifruti.sl.hortifruti.integration.focus.FocusNfeFailures;
import com.hortifruti.sl.hortifruti.model.operation.ExternalOperation;
import com.hortifruti.sl.hortifruti.model.operation.ExternalOperationType;
import com.hortifruti.sl.hortifruti.service.operation.ExternalOperationReconciler;
import com.hortifruti.sl.hortifruti.service.operation.ExternalOperationService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * Conciliação das operações de NF-e interrompidas. Só CONSULTA a Focus NFe (GET por ref): nunca
 * reenvia a emissão nem o cancelamento.
 */
@Slf4j
final class InvoiceOperationReconcilers {

  private InvoiceOperationReconcilers() {}

  /** Emissão: a Focus conhece a ref? Se sim e não foi rejeitada, conclui o registro local. */
  @Component
  @RequiredArgsConstructor
  static class IssueReconciler implements ExternalOperationReconciler {
    private final FiscalNoteFocusNfeClient focusNfeClient;
    private final IssueInvoice issueInvoice;
    private final ExternalOperationService operations;
    private final FiscalNoteXmlStorageService xmlStorage;

    @Override
    public ExternalOperationType type() {
      return ExternalOperationType.NFE_ISSUE;
    }

    @Override
    public void reconcile(ExternalOperation operation) {
      String ref = operation.getExternalRef();
      JsonNode node;
      try {
        node = focusNfeClient.fetchStatus(ref);
      } catch (Exception e) {
        if (FocusNfeFailures.isNotFound(e)) {
          operations.markFailed(
              operation.getId(),
              "Conciliação: a Focus NFe não conhece a ref — emissão não ocorreu");
        } else {
          operations.recordReconciliationAttempt(
              operation.getId(), "Consulta à Focus NFe falhou: " + e.getMessage());
        }
        return;
      }

      String status = node.path("status").asText("");
      if (status.isBlank()) {
        operations.recordReconciliationAttempt(
            operation.getId(), "Focus NFe sem status para a ref");
        return;
      }
      if (IssueInvoice.isRejectedStatus(status)) {
        operations.markFailed(
            operation.getId(),
            "Conciliação: nota rejeitada/cancelada na Focus (status=" + status + ")");
        return;
      }

      issueInvoice.registerIssuedInvoice(operation.getCombinedScoreId(), ref, operation.getId());
      log.warn(
          "[InvoiceReconciliation] NF-e ref={} confirmada na Focus (status={}) e registrada no"
              + " agrupamento {} pela conciliação",
          ref,
          status,
          operation.getCombinedScoreId());
      try {
        xmlStorage.triggerSaveAfterIssuance(ref);
      } catch (Exception e) {
        log.warn(
            "[InvoiceReconciliation] Não agendou o salvamento do XML da ref={}: {}",
            ref,
            e.getMessage());
      }
    }
  }

  /** Cancelamento: a nota está cancelada na Focus? Então aplica (idempotente) o efeito local. */
  @Component
  @RequiredArgsConstructor
  static class CancelReconciler implements ExternalOperationReconciler {
    private final FiscalNoteFocusNfeClient focusNfeClient;
    private final InvoiceCancellationRecordUpdater recordUpdater;
    private final ExternalOperationService operations;

    @Override
    public ExternalOperationType type() {
      return ExternalOperationType.NFE_CANCEL;
    }

    @Override
    public void reconcile(ExternalOperation operation) {
      String ref = operation.getExternalRef();
      JsonNode node;
      try {
        node = focusNfeClient.fetchStatus(ref);
      } catch (Exception e) {
        if (FocusNfeFailures.isNotFound(e)) {
          operations.markFailed(operation.getId(), "Conciliação: nota inexistente na Focus NFe");
        } else {
          operations.recordReconciliationAttempt(
              operation.getId(), "Consulta à Focus NFe falhou: " + e.getMessage());
        }
        return;
      }

      String status = node.path("status").asText("");
      if (status.contains("cancelado")) {
        if (recordUpdater.updateLocalRecordsBestEffort(ref)) {
          operations.markSucceeded(operation.getId());
        } else {
          operations.recordReconciliationAttempt(
              operation.getId(), "Cancelada na Focus; atualização local ainda incompleta");
        }
      } else if (status.contains("processando")) {
        operations.recordReconciliationAttempt(
            operation.getId(), "Cancelamento ainda em processamento (status=" + status + ")");
      } else {
        operations.markFailed(
            operation.getId(),
            "Conciliação: a Focus NFe mantém a nota com status '"
                + status
                + "' — cancelamento não efetivado");
      }
    }
  }
}
