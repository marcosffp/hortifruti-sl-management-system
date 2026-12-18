package com.hortifruti.sl.hortifruti.service.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hortifruti.sl.hortifruti.TestUsers;
import com.hortifruti.sl.hortifruti.dto.notification.ClientDocumentsRequest;
import com.hortifruti.sl.hortifruti.dto.notification.NotificationResponse;
import com.hortifruti.sl.hortifruti.exception.notification.NotificationException;
import com.hortifruti.sl.hortifruti.exception.notification.NotificationOutcomeUnknownException;
import com.hortifruti.sl.hortifruti.exception.operation.OperationException;
import com.hortifruti.sl.hortifruti.model.notification.NotificationChannel;
import com.hortifruti.sl.hortifruti.model.operation.IdempotentOperationType;
import com.hortifruti.sl.hortifruti.model.operation.OperationItemStatus;
import com.hortifruti.sl.hortifruti.service.operation.IdempotentOperationService;
import com.hortifruti.sl.hortifruti.service.operation.IdempotentOperationService.Claim;
import com.hortifruti.sl.hortifruti.service.operation.IdempotentOperationService.ClaimOutcome;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.multipart.MultipartFile;

/**
 * Orquestração do envio idempotente (sem banco: o service de operações é simulado). Prova a
 * classificação do que o provedor devolve e, principalmente, que uma repetição NUNCA volta a chamar
 * o provedor.
 */
class NotificationOperationServiceTest {

  private static final String KEY = "0123456789abcdef0123456789abcdef";

  private final NotificationService notifications = mock(NotificationService.class);
  private final IdempotentOperationService operations = mock(IdempotentOperationService.class);
  private final NotificationOperationService service =
      new NotificationOperationService(notifications, operations, new ObjectMapper());

  private final ClientDocumentsRequest request =
      new ClientDocumentsRequest(7L, NotificationChannel.EMAIL, "olá");
  private final List<MultipartFile> files =
      List.of(new MockMultipartFile("files", "a.pdf", "application/pdf", new byte[] {1, 2}));

  @BeforeEach
  void execute() {
    claimReturns(ClaimOutcome.EXECUTE, OperationItemStatus.PROCESSING, null, null);
  }

  private void claimReturns(
      ClaimOutcome outcome, OperationItemStatus status, String message, String detail) {
    when(operations.claim(eq(KEY), any(), any(), anyString(), anyString()))
        .thenReturn(new Claim(outcome, 10L, status, message, detail));
  }

  private NotificationResponse send() {
    return service.sendToClient(files, request, KEY, TestUsers.employee());
  }

  @Test
  void semChaveEnviaDiretoSemRegistrar() {
    when(notifications.sendDocumentsToClient(any(), any()))
        .thenReturn(new NotificationResponse(true, "ok"));

    NotificationResponse r = service.sendToClient(files, request, null, TestUsers.employee());

    assertThat(r.operationId()).isNull();
    verifyNoInteractions(operations);
  }

  @Test
  void chaveEmBrancoTambemEhLegado() {
    when(notifications.sendDocumentsToClient(any(), any()))
        .thenReturn(new NotificationResponse(true, "ok"));

    service.sendToClient(files, request, "  ", TestUsers.employee());

    verifyNoInteractions(operations);
  }

  @Test
  void sucessoConfirmadoRegistraSUCCEEDED() {
    when(notifications.sendDocumentsToClient(any(), any()))
        .thenReturn(NotificationResponse.withStatuses(true, "Enviado com sucesso", "OK", "N/A"));

    NotificationResponse r = send();

    assertThat(r.success()).isTrue();
    assertThat(r.operationId()).isEqualTo(KEY);
    assertThat(r.operationState()).isEqualTo("SUCCEEDED");
    verify(operations).succeed(eq(10L), eq("Enviado com sucesso"), anyString());
  }

  @Test
  void provedorQueRespondeuSuccessFalseEFalhaConfirmadaComOCanalEntregue() {
    when(notifications.sendDocumentsToClient(any(), any()))
        .thenReturn(NotificationResponse.withStatuses(false, "Falha no envio", "OK", "FALHA"));

    NotificationResponse r = send();

    assertThat(r.success()).isFalse();
    assertThat(r.operationState()).isEqualTo("FAILED");
    verify(operations).fail(eq(10L), eq("Falha no envio"), contains("\"emailStatus\":\"OK\""));
  }

  @Test
  void recusaAntesDoEnvioEFalhaConfirmadaEOErroHttpOriginalEPreservado() {
    NotificationException original = new NotificationException("Cliente sem e-mail cadastrado");
    when(notifications.sendDocumentsToClient(any(), any())).thenThrow(original);

    assertThatThrownBy(this::send).isSameAs(original);

    verify(operations).fail(10L, "Cliente sem e-mail cadastrado", null);
    verify(operations, never()).unknown(any(), any(), any());
  }

  @Test
  void resultadoDesconhecidoNaoEFalhaNemSucessoEAMensagemNaoMandaReenviar() {
    when(notifications.sendDocumentsToClient(any(), any()))
        .thenThrow(new NotificationOutcomeUnknownException("timeout no gateway"));

    NotificationResponse r = send();

    assertThat(r.success()).isFalse();
    assertThat(r.operationState()).isEqualTo("UNKNOWN");
    assertThat(r.message()).contains("verifique").doesNotContain("tente novamente");
    verify(operations).unknown(10L, "timeout no gateway", null);
    verify(operations, never()).fail(any(), any(), any());
    verify(operations, never()).succeed(any(), any(), any());
  }

  @Test
  void falhaInesperadaTambemEhDesconhecidaPoisNaoDaParaAfirmarQueNadaSaiu() {
    when(notifications.sendDocumentsToClient(any(), any()))
        .thenThrow(new IllegalStateException("bug"));

    NotificationResponse r = send();

    assertThat(r.operationState()).isEqualTo("UNKNOWN");
    verify(operations).unknown(eq(10L), anyString(), eq(null));
  }

  // ---- repetições: o provedor NUNCA é chamado -------------------------------------------------

  @Test
  void repeticaoAposSucessoDevolveOResultadoSemReenviar() {
    claimReturns(
        ClaimOutcome.REPLAY,
        OperationItemStatus.SUCCEEDED,
        "Enviado com sucesso",
        "{\"emailStatus\":\"OK\",\"whatsappStatus\":\"N/A\"}");

    NotificationResponse r = send();

    assertThat(r.success()).isTrue();
    assertThat(r.operationState()).isEqualTo("SUCCEEDED");
    assertThat(r.emailStatus()).isEqualTo("OK");
    verifyNoInteractions(notifications);
  }

  @Test
  void repeticaoAposFalhaDevolveAFalhaOriginal() {
    claimReturns(ClaimOutcome.REPLAY, OperationItemStatus.FAILED, "Falha no envio", null);

    NotificationResponse r = send();

    assertThat(r.success()).isFalse();
    assertThat(r.operationState()).isEqualTo("FAILED");
    verifyNoInteractions(notifications);
  }

  @Test
  void repeticaoAposResultadoIncertoContinuaIncertaENuncaReenvia() {
    claimReturns(ClaimOutcome.REPLAY, OperationItemStatus.UNKNOWN, "timeout", null);

    NotificationResponse r = send();

    assertThat(r.operationState()).isEqualTo("UNKNOWN");
    assertThat(r.success()).isFalse();
    verifyNoInteractions(notifications);
    verify(operations, never()).succeed(any(), any(), any());
    verify(operations, never()).fail(any(), any(), any());
  }

  @Test
  void cliqueDuploEnquantoProcessaNaoEnviaDeNovo() {
    claimReturns(ClaimOutcome.IN_PROGRESS, OperationItemStatus.PROCESSING, null, null);

    NotificationResponse r = send();

    assertThat(r.operationState()).isEqualTo("PROCESSING");
    assertThat(r.success()).isFalse();
    verifyNoInteractions(notifications);
  }

  @Test
  void itemCanceladoNaoEEnviado() {
    claimReturns(
        ClaimOutcome.CANCELLED,
        OperationItemStatus.CANCELLED,
        "Cancelado antes de ser processado.",
        null);

    NotificationResponse r = send();

    assertThat(r.operationState()).isEqualTo("CANCELLED");
    verifyNoInteractions(notifications);
  }

  @Test
  void mesmaChaveComConteudoDiferenteEhRecusadaSemEnviar() {
    when(operations.claim(eq(KEY), any(), any(), anyString(), anyString()))
        .thenThrow(OperationException.payloadMismatch());

    assertThatThrownBy(this::send).isInstanceOf(OperationException.class);

    verifyNoInteractions(notifications);
  }

  @Test
  void aImpressaoDigitalMudaComOConteudoMasNaoComARepeticao() {
    ArgumentCaptor<String> hash = ArgumentCaptor.forClass(String.class);
    when(notifications.sendDocumentsToClient(any(), any()))
        .thenReturn(new NotificationResponse(true, "ok"));

    send();
    service.sendToClient(
        List.of(new MockMultipartFile("files", "a.pdf", "application/pdf", new byte[] {9, 9})),
        request,
        KEY,
        TestUsers.employee());
    send();

    verify(operations, times(3))
        .claim(
            eq(KEY),
            eq(IdempotentOperationType.NOTIFICATION_CLIENT),
            any(),
            eq("client:7"),
            hash.capture());
    List<String> hashes = hash.getAllValues();
    assertThat(hashes.get(0)).isEqualTo(hashes.get(2)); // mesmo conteúdo, mesma impressão
    assertThat(hashes.get(0)).isNotEqualTo(hashes.get(1)); // anexo diferente
  }
}
