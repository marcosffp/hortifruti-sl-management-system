package com.hortifruti.sl.hortifruti.service.invoice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.hortifruti.sl.hortifruti.dto.invoice.InvoiceCancelResponse;
import com.hortifruti.sl.hortifruti.exception.invoice.InvoiceAlreadyCancelledException;
import com.hortifruti.sl.hortifruti.exception.invoice.InvoiceException;
import com.hortifruti.sl.hortifruti.integration.focus.FocusNfeApiClient;
import com.hortifruti.sl.hortifruti.model.operation.ExternalOperation;
import com.hortifruti.sl.hortifruti.model.operation.ExternalOperationType;
import com.hortifruti.sl.hortifruti.model.purchase.CombinedScore;
import com.hortifruti.sl.hortifruti.service.operation.ExternalOperationService;
import com.hortifruti.sl.hortifruti.service.purchase.combinedscore.CombinedScoreService;
import java.lang.reflect.Method;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.ResourceAccessException;

/**
 * Cancelamento de NF-e (Etapa 1): sem transação em volta do DELETE, operação registrada antes,
 * desfecho classificado (confirmado / processando / recusado / incerto) e falhas parciais
 * explícitas.
 */
class InvoiceCancelServiceTest {

  private static final long OP_ID = 31L;
  private static final String REF = "ref-1";
  private static final String JUST = "Cancelamento extemporâneo";

  FocusNfeApiClient focus = mock(FocusNfeApiClient.class);
  InvoiceCancellationRecordUpdater updater = mock(InvoiceCancellationRecordUpdater.class);
  FiscalNoteCancellationPoller poller = mock(FiscalNoteCancellationPoller.class);
  ExternalOperationService operations = mock(ExternalOperationService.class);
  CombinedScoreService scores = mock(CombinedScoreService.class);
  InvoiceCancelService service;

  @BeforeEach
  void setUp() {
    service = new InvoiceCancelService(focus, updater, poller, operations, scores);
    ExternalOperation op = ExternalOperation.start(ExternalOperationType.NFE_CANCEL, 1L, REF);
    ReflectionTestUtils.setField(op, "id", OP_ID);
    when(operations.begin(eq(ExternalOperationType.NFE_CANCEL), any(), eq(REF))).thenReturn(op);
    CombinedScore cs = CombinedScore.builder().id(1L).clientId(10L).build();
    when(scores.findByInvoiceRef(REF)).thenReturn(Optional.of(cs));
  }

  private static <T> T any() {
    return org.mockito.ArgumentMatchers.any();
  }

  @Test
  @DisplayName(
      "Confirmado na resposta síncrona: operação registrada ANTES do DELETE, local atualizado, SUCCEEDED")
  void canceladoSincrono() {
    when(focus.cancelInvoice(eq(REF), anyString())).thenReturn("{\"status\":\"cancelado\"}");
    when(updater.updateLocalRecordsBestEffort(REF)).thenReturn(true);

    InvoiceCancelResponse r = service.cancelInvoice(REF, JUST, true);

    assertThat(r.status()).isEqualTo("CANCELADO");
    InOrder ordem = inOrder(operations, focus, updater);
    ordem.verify(operations).begin(eq(ExternalOperationType.NFE_CANCEL), any(), eq(REF));
    ordem.verify(focus).cancelInvoice(eq(REF), anyString());
    ordem.verify(updater).updateLocalRecordsBestEffort(REF);
    ordem.verify(operations).markSucceeded(OP_ID);
    verify(poller, never()).triggerConfirmationAfterCancel(anyString());
  }

  @Test
  @DisplayName("Cancelamento extemporâneo marca a justificativa; regra fiscal inalterada")
  void extemporaneoMarcaJustificativa() {
    when(focus.cancelInvoice(eq(REF), anyString())).thenReturn("{\"status\":\"cancelado\"}");
    when(updater.updateLocalRecordsBestEffort(REF)).thenReturn(true);

    service.cancelInvoice(REF, JUST, true);

    verify(focus).cancelInvoice(REF, "[CANCELAMENTO EXTEMPORANEO] " + JUST);
  }

  @Test
  @DisplayName(
      "Falha parcial: cancelada na Focus mas local incompleto => EXTERNAL_CONFIRMED (conciliação refaz)")
  void canceladoComLocalIncompleto() {
    when(focus.cancelInvoice(eq(REF), anyString())).thenReturn("{\"status\":\"cancelado\"}");
    when(updater.updateLocalRecordsBestEffort(REF)).thenReturn(false);

    InvoiceCancelResponse r = service.cancelInvoice(REF, JUST, false);

    assertThat(r.status()).isEqualTo("CANCELADO"); // a Focus cancelou: o usuário não deve reenviar
    verify(operations).markExternalConfirmed(eq(OP_ID), anyString());
    verify(operations, never()).markSucceeded(anyLong());
  }

  @Test
  @DisplayName(
      "processando_cancelamento: PROCESSANDO, poller agendado, operação segue aberta, local intocado")
  void processando() {
    when(focus.cancelInvoice(eq(REF), anyString()))
        .thenReturn("{\"status\":\"processando_cancelamento\"}");

    InvoiceCancelResponse r = service.cancelInvoice(REF, JUST, false);

    assertThat(r.status()).isEqualTo("PROCESSANDO");
    verify(poller).triggerConfirmationAfterCancel(REF);
    verify(updater, never()).updateLocalRecordsBestEffort(anyString());
    verify(operations, never()).markSucceeded(anyLong());
    verify(operations, never()).markFailed(anyLong(), anyString());
  }

  @Test
  @DisplayName(
      "Executor saturado (poller rejeita): a Focus já aceitou, então segue PROCESSANDO (sem erro ao usuário)")
  void pollerRejeitadoNaoViraErro() {
    when(focus.cancelInvoice(eq(REF), anyString()))
        .thenReturn("{\"status\":\"processando_cancelamento\"}");
    doThrow(new java.util.concurrent.RejectedExecutionException("cheio"))
        .when(poller)
        .triggerConfirmationAfterCancel(REF);

    assertThat(service.cancelInvoice(REF, JUST, false).status()).isEqualTo("PROCESSANDO");
    verify(operations, never()).markUnknown(anyLong(), anyString());
  }

  @Test
  @DisplayName(
      "already_processed + GET confirma 'cancelado': trata como CANCELADO e aplica o efeito local")
  void jaCancelada() {
    when(focus.cancelInvoice(eq(REF), anyString()))
        .thenThrow(new InvoiceAlreadyCancelledException("já cancelada", new RuntimeException()));
    when(focus.sendGetRequest(REF, 0)).thenReturn("{\"status\":\"cancelado\"}");
    when(updater.updateLocalRecordsBestEffort(REF)).thenReturn(true);

    assertThat(service.cancelInvoice(REF, JUST, false).status()).isEqualTo("CANCELADO");
    verify(operations).markSucceeded(OP_ID);
  }

  @Test
  @DisplayName(
      "already_processed mas a nota segue AUTORIZADA (o código é só 'já processada' na doc da Focus): recusa, local intocado")
  void alreadyProcessedSemCancelamentoNaoMarcaCancelada() {
    when(focus.cancelInvoice(eq(REF), anyString()))
        .thenThrow(new InvoiceAlreadyCancelledException("já processada", new RuntimeException()));
    when(focus.sendGetRequest(REF, 0)).thenReturn("{\"status\":\"autorizado\"}");

    assertThatThrownBy(() -> service.cancelInvoice(REF, JUST, false))
        .isInstanceOf(InvoiceException.class)
        .hasMessageContaining("não está cancelada")
        .hasMessageNotContaining("incerto");

    verify(updater, never()).updateLocalRecordsBestEffort(anyString());
    verify(operations).markFailed(eq(OP_ID), anyString());
  }

  @Test
  @DisplayName(
      "already_processed e a confirmação por GET falha: desfecho INCERTO (UNKNOWN), local intocado")
  void alreadyProcessedSemConfirmacaoFicaIncerto() {
    when(focus.cancelInvoice(eq(REF), anyString()))
        .thenThrow(new InvoiceAlreadyCancelledException("já processada", new RuntimeException()));
    when(focus.sendGetRequest(REF, 0)).thenThrow(new InvoiceException("fora"));

    assertThatThrownBy(() -> service.cancelInvoice(REF, JUST, false))
        .isInstanceOf(InvoiceException.class)
        .hasMessageContaining("não foi possível confirmar");

    verify(operations).markUnknown(eq(OP_ID), anyString());
    verify(updater, never()).updateLocalRecordsBestEffort(anyString());
  }

  @Test
  @DisplayName(
      "Resposta 'erro_cancelamento' (documentada para o DELETE): recusa DEFINITIVA com a mensagem da Sefaz, FAILED, sem poller")
  void erroCancelamentoEhRecusaDefinitiva() {
    when(focus.cancelInvoice(eq(REF), anyString()))
        .thenReturn("{\"status\":\"erro_cancelamento\",\"mensagem_sefaz\":\"Rejeicao 501\"}");

    assertThatThrownBy(() -> service.cancelInvoice(REF, JUST, false))
        .isInstanceOf(InvoiceException.class)
        .hasMessageContaining("recusou o cancelamento")
        .hasMessageContaining("Rejeicao 501")
        .hasMessageNotContaining("incerto");

    verify(operations).markFailed(eq(OP_ID), anyString());
    verify(poller, never()).triggerConfirmationAfterCancel(anyString());
    verify(updater, never()).updateLocalRecordsBestEffort(anyString());
  }

  @Test
  @DisplayName(
      "Timeout: resultado INCERTO => operação UNKNOWN e mensagem manda conferir (não 'nada aconteceu')")
  void timeoutFicaIncerto() {
    when(focus.cancelInvoice(eq(REF), anyString()))
        .thenThrow(new InvoiceException("timeout", new ResourceAccessException("Read timed out")));

    assertThatThrownBy(() -> service.cancelInvoice(REF, JUST, false))
        .isInstanceOf(InvoiceException.class)
        .hasMessageContaining("resultado na Focus NFe é incerto");

    verify(operations).markUnknown(eq(OP_ID), anyString());
    verify(operations, never()).markFailed(anyLong(), anyString());
    verify(updater, never()).updateLocalRecordsBestEffort(anyString());
  }

  @Test
  @DisplayName(
      "Rejeição 4xx da Focus: cancelamento comprovadamente NÃO ocorreu => FAILED, local intocado")
  void rejeicaoDefinitiva() {
    when(focus.cancelInvoice(eq(REF), anyString()))
        .thenThrow(
            new InvoiceException(
                "Erro ao cancelar a NF-e",
                HttpClientErrorException.create(
                    HttpStatus.UNPROCESSABLE_ENTITY, "x", null, null, null)));

    assertThatThrownBy(() -> service.cancelInvoice(REF, JUST, false))
        .isInstanceOf(InvoiceException.class)
        .hasMessageNotContaining("incerto");

    verify(operations).markFailed(eq(OP_ID), anyString());
    verify(updater, never()).updateLocalRecordsBestEffort(anyString());
  }

  @Test
  @DisplayName("Justificativa inválida (validação local, antes do HTTP) => FAILED")
  void justificativaInvalida() {
    when(focus.cancelInvoice(eq(REF), anyString()))
        .thenThrow(new IllegalArgumentException("curta"));

    assertThatThrownBy(() -> service.cancelInvoice(REF, "curta", false))
        .isInstanceOf(InvoiceException.class);

    verify(operations).markFailed(eq(OP_ID), anyString());
  }

  @Test
  @DisplayName(
      "Falha ao registrar a operação (banco fora) impede o DELETE: nada é enviado às cegas")
  void semOperacaoNaoEnviaCancelamento() {
    when(operations.begin(any(), any(), anyString()))
        .thenThrow(new IllegalStateException("db fora"));

    assertThatThrownBy(() -> service.cancelInvoice(REF, JUST, false))
        .isInstanceOf(IllegalStateException.class);

    verify(focus, never()).cancelInvoice(anyString(), anyString());
  }

  @Test
  @DisplayName(
      "cancelInvoice não é @Transactional (jakarta nem Spring): o DELETE roda sem transação")
  void naoEhTransacional() throws Exception {
    Method m =
        InvoiceCancelService.class.getMethod(
            "cancelInvoice", String.class, String.class, boolean.class);
    assertThat(m.isAnnotationPresent(jakarta.transaction.Transactional.class)).isFalse();
    assertThat(
            m.isAnnotationPresent(org.springframework.transaction.annotation.Transactional.class))
        .isFalse();
  }
}
