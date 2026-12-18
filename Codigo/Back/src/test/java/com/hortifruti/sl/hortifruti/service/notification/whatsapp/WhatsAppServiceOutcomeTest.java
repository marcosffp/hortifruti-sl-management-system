package com.hortifruti.sl.hortifruti.service.notification.whatsapp;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.hortifruti.sl.hortifruti.exception.notification.NotificationException;
import com.hortifruti.sl.hortifruti.exception.notification.NotificationOutcomeUnknownException;
import com.hortifruti.sl.hortifruti.integration.whatsapp.UltraMsgClient;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Classificação de falhas do WhatsApp: recusa/validação ANTES do envio é falha confirmada; queda
 * depois de a chamada sair, ou depois de parte das mensagens entregues, é resultado DESCONHECIDO.
 * Nenhuma chamada real: o cliente HTTP é simulado.
 */
class WhatsAppServiceOutcomeTest {

  private final UltraMsgClient client = mock(UltraMsgClient.class);
  private final WhatsAppService service = new WhatsAppService(client);

  private static final UltraMsgClient.Result OK =
      new UltraMsgClient.Result(true, "{\"sent\":\"true\"}");
  private static final UltraMsgClient.Result REFUSED =
      new UltraMsgClient.Result(false, "{\"error\":\"invalid token\"}");

  @Test
  void numeroInvalidoEFalhaConfirmadaENaoChamaOProvedor() {
    assertThatThrownBy(() -> service.sendTextMessage("123", "oi"))
        .isInstanceOf(NotificationException.class)
        .isNotInstanceOf(NotificationOutcomeUnknownException.class)
        .hasMessageContaining("inválido");
    verify(client, never()).sendChat(anyString(), anyString());
  }

  @Test
  void numeroVazioEFalhaConfirmada() {
    assertThatThrownBy(() -> service.sendTextMessage("  ", "oi"))
        .isInstanceOf(NotificationException.class)
        .isNotInstanceOf(NotificationOutcomeUnknownException.class);
  }

  @Test
  void excecaoDeRedeDepoisDeSairAChamadaEDesconhecida() {
    when(client.sendChat(anyString(), anyString()))
        .thenThrow(new RuntimeException("Read timed out"));

    assertThatThrownBy(() -> service.sendTextMessage("31999998888", "oi"))
        .isInstanceOf(NotificationOutcomeUnknownException.class)
        .hasMessageContaining("pode ter ocorrido");
  }

  @Test
  void provedorQueRecusaDocumentoEFalhaConfirmadaENaoDesconhecida() {
    when(client.sendDocument(anyString(), anyString(), any(), anyString())).thenReturn(REFUSED);

    assertThatThrownBy(() -> service.sendDocument("31999998888", "m", new byte[] {1}, "a.pdf"))
        .isInstanceOf(NotificationException.class)
        .isNotInstanceOf(NotificationOutcomeUnknownException.class);
  }

  @Test
  void excecaoAoEnviarDocumentoEDesconhecida() {
    when(client.sendDocument(anyString(), anyString(), any(), anyString()))
        .thenThrow(new RuntimeException("connection reset"));

    assertThatThrownBy(() -> service.sendDocument("31999998888", "m", new byte[] {1}, "a.pdf"))
        .isInstanceOf(NotificationOutcomeUnknownException.class);
  }

  @Test
  void falhaNoDocumentoDepoisDoTextoEntregueEDesconhecidaPorqueParteJaFoi() {
    when(client.sendChat(anyString(), anyString())).thenReturn(OK);
    when(client.sendDocument(anyString(), anyString(), any(), anyString())).thenReturn(REFUSED);

    assertThatThrownBy(
            () ->
                service.sendMultipleDocuments(
                    "31999998888", "oi", List.of(new byte[] {1}), List.of("a.pdf")))
        .isInstanceOf(NotificationOutcomeUnknownException.class)
        .hasMessageContaining("parte das mensagens já foi entregue");
  }

  @Test
  void falhaNoPrimeiroPassoSemNadaEntregueContinuaConfirmada() {
    when(client.sendChat(anyString(), anyString()))
        .thenReturn(new UltraMsgClient.Result(false, ""));
    when(client.sendDocument(anyString(), anyString(), any(), anyString())).thenReturn(REFUSED);

    assertThatThrownBy(
            () ->
                service.sendMultipleDocuments(
                    "31999998888", "oi", List.of(new byte[] {1}), List.of("a.pdf")))
        .isInstanceOf(NotificationException.class)
        .isNotInstanceOf(NotificationOutcomeUnknownException.class);
  }

  @Test
  void sucessoCompletoDevolveTrue() {
    when(client.sendChat(anyString(), anyString())).thenReturn(OK);
    when(client.sendDocument(anyString(), anyString(), any(), anyString())).thenReturn(OK);

    assertThat(
            service.sendMultipleDocuments(
                "31999998888", "oi", List.of(new byte[] {1}), List.of("a.pdf")))
        .isTrue();
  }
}
