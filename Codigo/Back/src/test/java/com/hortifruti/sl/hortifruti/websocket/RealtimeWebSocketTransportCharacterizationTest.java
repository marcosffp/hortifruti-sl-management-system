package com.hortifruti.sl.hortifruti.websocket;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.RETURNS_SELF;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.hortifruti.sl.hortifruti.config.realtime.RealtimeWebSocketConfig;
import com.hortifruti.sl.hortifruti.service.realtime.RealtimeNotificationRegistry;
import com.hortifruti.sl.hortifruti.service.realtime.RealtimeTicketService;
import java.net.URI;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.http.server.ServletServerHttpRequest;
import org.springframework.http.server.ServletServerHttpResponse;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistration;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry;

/**
 * Caracterização do transporte WebSocket ({@code /ws/realtime}): registro do endpoint, origens
 * permitidas, autenticação do handshake por ticket de uso único, e ciclo de vida das sessões
 * (conexão/desconexão). Roda antes e depois da mudança de pacote do handler/interceptor.
 */
class RealtimeWebSocketTransportCharacterizationTest {

  private static ServletServerHttpRequest requisicaoComTicket(String ticket) {
    MockHttpServletRequest req = new MockHttpServletRequest("GET", "/ws/realtime");
    if (ticket != null) {
      req.setParameter("ticket", ticket);
    }
    return new ServletServerHttpRequest(req);
  }

  @Test
  void configRegistraOEndpointComInterceptorEOrigensDoFrontEDoBackend() {
    RealtimeWebSocketHandler handler = mock(RealtimeWebSocketHandler.class);
    AuthHandshakeInterceptor interceptor = mock(AuthHandshakeInterceptor.class);
    RealtimeWebSocketConfig config = new RealtimeWebSocketConfig(handler, interceptor);
    ReflectionTestUtils.setField(config, "frontendUrl", "https://front.exemplo");
    ReflectionTestUtils.setField(config, "backendUrl", "https://back.exemplo");
    WebSocketHandlerRegistry registry = mock(WebSocketHandlerRegistry.class);
    WebSocketHandlerRegistration registration =
        mock(WebSocketHandlerRegistration.class, RETURNS_SELF);
    when(registry.addHandler(handler, "/ws/realtime")).thenReturn(registration);

    config.registerWebSocketHandlers(registry);

    verify(registry).addHandler(handler, "/ws/realtime");
    verify(registration).addInterceptors(interceptor);
    verify(registration).setAllowedOrigins("https://front.exemplo", "https://back.exemplo");
  }

  @Test
  void handshakeComTicketValidoAceitaEGuardaUsuarioIdNosAtributos() {
    RealtimeTicketService tickets = new RealtimeTicketService();
    String ticket = tickets.emitir(5L);
    AuthHandshakeInterceptor interceptor = new AuthHandshakeInterceptor(tickets);
    Map<String, Object> atributos = new HashMap<>();

    boolean aceito =
        interceptor.beforeHandshake(
            requisicaoComTicket(ticket),
            new ServletServerHttpResponse(new MockHttpServletResponse()),
            null,
            atributos);

    assertThat(aceito).isTrue();
    assertThat(atributos).containsEntry("usuarioId", 5L);
  }

  @Test
  void handshakeRecusaTicketAusenteInvalidoOuJaConsumido() {
    RealtimeTicketService tickets = new RealtimeTicketService();
    AuthHandshakeInterceptor interceptor = new AuthHandshakeInterceptor(tickets);
    String ticket = tickets.emitir(5L);
    Map<String, Object> atributos = new HashMap<>();
    var resp = new ServletServerHttpResponse(new MockHttpServletResponse());

    assertThat(interceptor.beforeHandshake(requisicaoComTicket(null), resp, null, atributos))
        .isFalse();
    assertThat(interceptor.beforeHandshake(requisicaoComTicket("inventado"), resp, null, atributos))
        .isFalse();
    assertThat(interceptor.beforeHandshake(requisicaoComTicket(ticket), resp, null, atributos))
        .isTrue();
    assertThat(interceptor.beforeHandshake(requisicaoComTicket(ticket), resp, null, atributos))
        .isFalse();
    assertThat(atributos).hasSize(1);
  }

  @Test
  void conexaoRegistraASessaoEDesconexaoARemove() {
    RealtimeNotificationRegistry registry = mock(RealtimeNotificationRegistry.class);
    RealtimeWebSocketHandler handler = new RealtimeWebSocketHandler(registry);
    WebSocketSession session = mock(WebSocketSession.class);
    when(session.getAttributes()).thenReturn(Map.of("usuarioId", 8L));

    handler.afterConnectionEstablished(session);
    verify(registry).registrar(8L, session);

    handler.afterConnectionClosed(session, CloseStatus.NORMAL);
    verify(registry).remover(8L, session);
  }

  @Test
  void mensagensRecebidasDoClienteSaoIgnoradas() throws Exception {
    RealtimeNotificationRegistry registry = mock(RealtimeNotificationRegistry.class);
    RealtimeWebSocketHandler handler = new RealtimeWebSocketHandler(registry);
    WebSocketSession session = mock(WebSocketSession.class);
    when(session.getUri()).thenReturn(URI.create("ws://x/ws/realtime"));

    handler.handleMessage(session, new org.springframework.web.socket.TextMessage("oi"));

    verify(registry, org.mockito.Mockito.never()).registrar(any(), any());
    verify(session, org.mockito.Mockito.never()).sendMessage(any());
    verify(session, org.mockito.Mockito.never()).close(any());
  }
}
