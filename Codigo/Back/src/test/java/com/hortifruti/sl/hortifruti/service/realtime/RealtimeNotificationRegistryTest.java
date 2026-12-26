package com.hortifruti.sl.hortifruti.service.realtime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hortifruti.sl.hortifruti.model.purchase.StatusCaptura;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;

/**
 * Contrato dos eventos WebSocket (payload JSON exato, destinatários, melhor esforço). Escrito ANTES
 * da Etapa 2.1-d com as strings de payload abaixo; depois que o registry deixou de receber o enum
 * {@code StatusCaptura} (passou a receber o nome do estado) as strings esperadas NÃO mudaram — só a
 * forma de chamar. O enum aparece aqui apenas para provar que TODOS os estados de {@code purchase}
 * geram o payload esperado.
 */
class RealtimeNotificationRegistryTest {

  /** Chaves em JSON exatamente como o front recebe hoje. */
  private static final Map<StatusCaptura, String> PAYLOAD_ESPERADO =
      Map.of(
          StatusCaptura.RECEBIDA,
              "{\"type\":\"captura-atualizada\",\"capturaId\":99,\"status\":\"RECEBIDA\"}",
          StatusCaptura.EXTRAINDO,
              "{\"type\":\"captura-atualizada\",\"capturaId\":99,\"status\":\"EXTRAINDO\"}",
          StatusCaptura.PRONTA,
              "{\"type\":\"captura-atualizada\",\"capturaId\":99,\"status\":\"PRONTA\"}",
          StatusCaptura.ERRO,
              "{\"type\":\"captura-atualizada\",\"capturaId\":99,\"status\":\"ERRO\"}",
          StatusCaptura.CONFIRMADA,
              "{\"type\":\"captura-atualizada\",\"capturaId\":99,\"status\":\"CONFIRMADA\"}",
          StatusCaptura.DESCARTADA,
              "{\"type\":\"captura-atualizada\",\"capturaId\":99,\"status\":\"DESCARTADA\"}");

  RealtimeNotificationRegistry registry = new RealtimeNotificationRegistry(new ObjectMapper());

  private static WebSocketSession sessaoAberta() {
    WebSocketSession s = mock(WebSocketSession.class);
    when(s.isOpen()).thenReturn(true);
    return s;
  }

  private static List<String> enviados(WebSocketSession s) throws IOException {
    ArgumentCaptor<TextMessage> c = ArgumentCaptor.forClass(TextMessage.class);
    verify(s, org.mockito.Mockito.atLeast(0)).sendMessage(c.capture());
    List<String> out = new ArrayList<>();
    c.getAllValues().forEach(m -> out.add(m.getPayload()));
    return out;
  }

  @Test
  void todosOsEstadosTemPayloadExatoDefinidoPeloContrato() {
    assertThat(PAYLOAD_ESPERADO)
        .containsKeys(StatusCaptura.values())
        .hasSize(StatusCaptura.values().length);
  }

  @ParameterizedTest
  @EnumSource(StatusCaptura.class)
  void capturaAtualizadaEnviaPayloadExatoParaCadaEstado(StatusCaptura status) throws Exception {
    WebSocketSession s = sessaoAberta();
    registry.registrar(7L, s);

    registry.notificarCapturaAtualizada(7L, 99L, status.name());

    assertThat(enviados(s)).containsExactly(PAYLOAD_ESPERADO.get(status));
  }

  @Test
  void estadoNuloViraStatusNullNoJson() throws Exception {
    WebSocketSession s = sessaoAberta();
    registry.registrar(7L, s);

    registry.notificarCapturaAtualizada(7L, 99L, null);

    assertThat(enviados(s))
        .containsExactly("{\"type\":\"captura-atualizada\",\"capturaId\":99,\"status\":null}");
  }

  @Test
  void dispositivoPareadoEnviaPayloadExato() throws Exception {
    WebSocketSession s = sessaoAberta();
    registry.registrar(7L, s);

    registry.notificarDispositivoPareado(7L);

    assertThat(enviados(s)).containsExactly("{\"type\":\"dispositivo-pareado\"}");
  }

  @Test
  void soOsDestinatariosDoUsuarioRecebem_eTodasAsSuasSessoes() throws Exception {
    WebSocketSession a1 = sessaoAberta();
    WebSocketSession a2 = sessaoAberta();
    WebSocketSession outro = sessaoAberta();
    registry.registrar(1L, a1);
    registry.registrar(1L, a2);
    registry.registrar(2L, outro);

    registry.notificarCapturaAtualizada(1L, 99L, "PRONTA");

    assertThat(enviados(a1)).hasSize(1);
    assertThat(enviados(a2)).hasSize(1);
    verify(outro, never()).sendMessage(any());
  }

  @Test
  void semConexaoNaoFazNada_eSessaoFechadaNaoRecebe() throws Exception {
    registry.notificarCapturaAtualizada(5L, 1L, "ERRO"); // sem sessões: não lança

    WebSocketSession fechada = mock(WebSocketSession.class);
    when(fechada.isOpen()).thenReturn(false);
    registry.registrar(5L, fechada);
    registry.notificarCapturaAtualizada(5L, 1L, "ERRO");
    verify(fechada, never()).sendMessage(any());
  }

  @Test
  void falhaNoEnvioRemoveASessaoEOutrasContinuamRecebendo() throws Exception {
    WebSocketSession quebrada = sessaoAberta();
    doThrow(new IOException("fechou")).when(quebrada).sendMessage(any());
    WebSocketSession boa = sessaoAberta();
    registry.registrar(3L, quebrada);
    registry.registrar(3L, boa);

    registry.notificarCapturaAtualizada(3L, 99L, "PRONTA");
    registry.notificarCapturaAtualizada(3L, 99L, "ERRO");

    assertThat(enviados(boa)).hasSize(2);
    verify(quebrada).sendMessage(any()); // só a 1ª tentativa: foi removida depois da falha
  }

  @Test
  void removerEncerraAsNotificacoes() throws Exception {
    WebSocketSession s = sessaoAberta();
    registry.registrar(4L, s);
    registry.remover(4L, s);

    registry.notificarDispositivoPareado(4L);

    verify(s, never()).sendMessage(any());
  }
}
