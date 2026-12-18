package com.hortifruti.sl.hortifruti.service.invoice;

import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hortifruti.sl.hortifruti.exception.invoice.InvoiceException;
import com.hortifruti.sl.hortifruti.model.operation.ExternalOperation;
import com.hortifruti.sl.hortifruti.model.operation.ExternalOperationType;
import com.hortifruti.sl.hortifruti.service.operation.ExternalOperationService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.ResourceAccessException;

/** Conciliação de NF-e: só CONSULTA a Focus (fetchStatus); nunca reenvia emissão/cancelamento. */
class InvoiceOperationReconcilersTest {

  private static final long OP_ID = 5L;

  FiscalNoteFocusNfeClient focus = mock(FiscalNoteFocusNfeClient.class);
  IssueInvoice issueInvoice = mock(IssueInvoice.class);
  ExternalOperationService operations = mock(ExternalOperationService.class);
  FiscalNoteXmlStorageService xml = mock(FiscalNoteXmlStorageService.class);
  InvoiceCancellationRecordUpdater updater = mock(InvoiceCancellationRecordUpdater.class);
  ObjectMapper mapper = new ObjectMapper();

  InvoiceOperationReconcilers.IssueReconciler issue;
  InvoiceOperationReconcilers.CancelReconciler cancel;

  @BeforeEach
  void setUp() {
    issue = new InvoiceOperationReconcilers.IssueReconciler(focus, issueInvoice, operations, xml);
    cancel = new InvoiceOperationReconcilers.CancelReconciler(focus, updater, operations);
  }

  private ExternalOperation op(ExternalOperationType type) {
    ExternalOperation op = ExternalOperation.start(type, 1L, "ref-1");
    ReflectionTestUtils.setField(op, "id", OP_ID);
    return op;
  }

  private static InvoiceException notFound() {
    return new InvoiceException(
        "Erro ao consultar a NFe",
        HttpClientErrorException.create(HttpStatus.NOT_FOUND, "nf", null, null, null));
  }

  // ----------------------------------------------------------------------------- emissão

  @Test
  @DisplayName(
      "Emissão: Focus conhece a ref (autorizada) => conclui o registro local e dispara o XML")
  void emissaoConfirmada() throws Exception {
    when(focus.fetchStatus("ref-1")).thenReturn(mapper.readTree("{\"status\":\"autorizado\"}"));

    issue.reconcile(op(ExternalOperationType.NFE_ISSUE));

    verify(issueInvoice).registerIssuedInvoice(1L, "ref-1", OP_ID);
    verify(xml).triggerSaveAfterIssuance("ref-1");
  }

  @Test
  @DisplayName("Emissão: ainda processando na Focus também conta como emitida (não rejeitada)")
  void emissaoEmProcessamento() throws Exception {
    when(focus.fetchStatus("ref-1"))
        .thenReturn(mapper.readTree("{\"status\":\"processando_autorizacao\"}"));

    issue.reconcile(op(ExternalOperationType.NFE_ISSUE));

    verify(issueInvoice).registerIssuedInvoice(1L, "ref-1", OP_ID);
  }

  @Test
  @DisplayName("Emissão: rejeitada pela Sefaz => operação FAILED, nada registrado")
  void emissaoRejeitada() throws Exception {
    when(focus.fetchStatus("ref-1"))
        .thenReturn(mapper.readTree("{\"status\":\"erro_autorizacao\"}"));

    issue.reconcile(op(ExternalOperationType.NFE_ISSUE));

    verify(operations).markFailed(eq(OP_ID), anyString());
    verify(issueInvoice, never()).registerIssuedInvoice(anyLong(), anyString(), anyLong());
  }

  @Test
  @DisplayName("Emissão: Focus responde 404 => comprovadamente não emitida => FAILED")
  void emissaoInexistente() throws Exception {
    when(focus.fetchStatus("ref-1")).thenThrow(notFound());

    issue.reconcile(op(ExternalOperationType.NFE_ISSUE));

    verify(operations).markFailed(eq(OP_ID), anyString());
  }

  @Test
  @DisplayName("Emissão: consulta falha (rede) => apenas registra tentativa; operação segue aberta")
  void emissaoConsultaFalha() throws Exception {
    when(focus.fetchStatus("ref-1"))
        .thenThrow(new InvoiceException("x", new ResourceAccessException("timeout")));

    issue.reconcile(op(ExternalOperationType.NFE_ISSUE));

    verify(operations).recordReconciliationAttempt(eq(OP_ID), anyString());
    verify(operations, never()).markFailed(anyLong(), anyString());
    verify(issueInvoice, never()).registerIssuedInvoice(anyLong(), anyString(), anyLong());
  }

  @Test
  @DisplayName("Emissão: resposta sem status não decide nada")
  void emissaoSemStatus() throws Exception {
    when(focus.fetchStatus("ref-1")).thenReturn(mapper.readTree("{}"));

    issue.reconcile(op(ExternalOperationType.NFE_ISSUE));

    verify(operations).recordReconciliationAttempt(eq(OP_ID), anyString());
  }

  // ----------------------------------------------------------------------------- cancelamento

  @Test
  @DisplayName("Cancelamento: Focus mostra 'cancelado' => aplica o efeito local e fecha SUCCEEDED")
  void cancelamentoConfirmado() throws Exception {
    when(focus.fetchStatus("ref-1")).thenReturn(mapper.readTree("{\"status\":\"cancelado\"}"));
    when(updater.updateLocalRecordsBestEffort("ref-1")).thenReturn(true);

    cancel.reconcile(op(ExternalOperationType.NFE_CANCEL));

    verify(operations).markSucceeded(OP_ID);
  }

  @Test
  @DisplayName(
      "Cancelamento: cancelada na Focus mas efeito local ainda incompleto => tenta de novo depois")
  void cancelamentoLocalIncompleto() throws Exception {
    when(focus.fetchStatus("ref-1")).thenReturn(mapper.readTree("{\"status\":\"cancelado\"}"));
    when(updater.updateLocalRecordsBestEffort("ref-1")).thenReturn(false);

    cancel.reconcile(op(ExternalOperationType.NFE_CANCEL));

    verify(operations, never()).markSucceeded(anyLong());
    verify(operations).recordReconciliationAttempt(eq(OP_ID), anyString());
  }

  @Test
  @DisplayName("Cancelamento: ainda processando_cancelamento => aguarda")
  void cancelamentoEmProcessamento() throws Exception {
    when(focus.fetchStatus("ref-1"))
        .thenReturn(mapper.readTree("{\"status\":\"processando_cancelamento\"}"));

    cancel.reconcile(op(ExternalOperationType.NFE_CANCEL));

    verify(operations).recordReconciliationAttempt(eq(OP_ID), anyString());
    verify(updater, never()).updateLocalRecordsBestEffort(anyString());
  }

  @Test
  @DisplayName(
      "Cancelamento: nota continua autorizada (cancelamento recusado) => FAILED, local intacto")
  void cancelamentoRecusado() throws Exception {
    when(focus.fetchStatus("ref-1")).thenReturn(mapper.readTree("{\"status\":\"autorizado\"}"));

    cancel.reconcile(op(ExternalOperationType.NFE_CANCEL));

    verify(operations).markFailed(eq(OP_ID), anyString());
    verify(updater, never()).updateLocalRecordsBestEffort(anyString());
  }
}
