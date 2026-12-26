package com.hortifruti.sl.hortifruti.service.realtime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hortifruti.sl.hortifruti.config.JacksonConfig;
import java.io.IOException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketMessage;
import org.springframework.web.socket.WebSocketSession;

/**
 * Caracterização do contrato de eventos em tempo real: payloads JSON EXATOS que o frontend ({@code
 * useRealtimeSocket}) consome, destinatário (por usuário), sessões fechadas e falha de envio.
 */
class RealtimeNotificationRegistryCharacterizationTest {

  private RealtimeNotificationRegistry registry;

  @BeforeEach
  void preparar() {
    ObjectMapper mapper = new JacksonConfig().objectMapper();
    registry = new RealtimeNotificationRegistry(mapper);
  }

  private WebSocketSession sessaoAberta() {
    WebSocketSession s = mock(WebSocketSession.class);
    when(s.isOpen()).thenReturn(true);
    return s;
  }

  private static String payload(WebSocketSession s) throws IOException {
    ArgumentCaptor<WebSocketMessage<?>> c = ArgumentCaptor.forClass(WebSocketMessage.class);
    verify(s).sendMessage(c.capture());
    assertThat(c.getValue()).isInstanceOf(TextMessage.class);
    return ((TextMessage) c.getValue()).getPayload();
  }

  @Test
  void dispositivoPareadoEnviaOPayloadExatoSoParaAsSessoesDoUsuario() throws Exception {
    WebSocketSession doUsuario = sessaoAberta();
    WebSocketSession outroUsuario = sessaoAberta();
    registry.registrar(1L, doUsuario);
    registry.registrar(2L, outroUsuario);

    registry.notificarDispositivoPareado(1L);

    assertThat(payload(doUsuario)).isEqualTo("{\"type\":\"dispositivo-pareado\"}");
    verify(outroUsuario, never()).sendMessage(any());
  }

  @Test
  void capturaAtualizadaEnviaOPayloadExatoComStatusComoTextoRecebido() throws Exception {
    WebSocketSession s = sessaoAberta();
    registry.registrar(1L, s);

    registry.notificarCapturaAtualizada(1L, 42L, "PRONTA");

    assertThat(payload(s))
        .isEqualTo("{\"type\":\"captura-atualizada\",\"capturaId\":42,\"status\":\"PRONTA\"}");
  }

  @Test
  void variasSessoesDoMesmoUsuarioTodasRecebem() throws Exception {
    WebSocketSession a = sessaoAberta();
    WebSocketSession b = sessaoAberta();
    registry.registrar(1L, a);
    registry.registrar(1L, b);

    registry.notificarDispositivoPareado(1L);

    verify(a).sendMessage(any());
    verify(b).sendMessage(any());
  }

  @Test
  void sessaoFechadaNaoRecebeENaoEhRemovidaPeloEnvio() throws Exception {
    WebSocketSession fechada = mock(WebSocketSession.class);
    when(fechada.isOpen()).thenReturn(false);
    registry.registrar(1L, fechada);

    registry.notificarDispositivoPareado(1L);

    verify(fechada, never()).sendMessage(any());
  }

  @Test
  void falhaDeEnvioRemoveSoASessaoComFalhaEAsDemaisContinuamRecebendo() throws Exception {
    WebSocketSession quebrada = sessaoAberta();
    doThrow(new IOException("conexão caiu")).when(quebrada).sendMessage(any());
    WebSocketSession saudavel = sessaoAberta();
    registry.registrar(1L, quebrada);
    registry.registrar(1L, saudavel);

    registry.notificarDispositivoPareado(1L);
    registry.notificarDispositivoPareado(1L);

    verify(quebrada, times(1)).sendMessage(any());
    verify(saudavel, times(2)).sendMessage(any());
  }

  @Test
  void semConexaoAbertaNaoHaNadaAEnviarENadaLanca() {
    registry.notificarDispositivoPareado(99L);
    registry.notificarCapturaAtualizada(99L, 1L, "PRONTA");
  }

  @Test
  void removerSessaoParaDeReceberERemoverInexistenteEhInofensivo() throws Exception {
    WebSocketSession s = sessaoAberta();
    registry.registrar(1L, s);
    registry.remover(1L, s);
    registry.remover(1L, s);
    registry.remover(7L, s);

    registry.notificarDispositivoPareado(1L);

    verify(s, never()).sendMessage(any());
  }

  @Test
  void falhaDeSerializacaoNaoPropagaENaoEnviaNada() throws Exception {
    ObjectMapper quebrado = mock(ObjectMapper.class);
    when(quebrado.writeValueAsString(any()))
        .thenThrow(
            new com.fasterxml.jackson.core.JsonGenerationException(
                "x", (com.fasterxml.jackson.core.JsonGenerator) null));
    RealtimeNotificationRegistry r = new RealtimeNotificationRegistry(quebrado);
    WebSocketSession s = sessaoAberta();
    r.registrar(1L, s);

    r.notificarDispositivoPareado(1L);

    verify(s, never()).sendMessage(any());
  }
}
