package com.hortifruti.sl.hortifruti.service.realtime;

import java.io.IOException;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArraySet;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import tools.jackson.databind.ObjectMapper;

/**
 * Registro em memória das conexões WebSocket abertas por usuário (PC), pra empurrar eventos assim
 * que algo muda no backend — pareamento de dispositivo concluído ({@code
 * service.device.DispositivoVinculadoService}) ou captura de nota mudando de status ({@link
 * com.hortifruti.sl.hortifruti.service.purchase.nota.CapturaExtracaoAsyncService}). Substitui o
 * mecanismo anterior baseado em SSE: WebSocket não sofre do buffering que proxies HTTP (like o
 * rewrite do Next.js) aplicam em streams — a conexão é bidirecional e o navegador reconecta sozinho
 * via {@code useRealtimeSocket} no front, sem depender de nenhum timeout controlado do lado do
 * servidor.
 *
 * <p>Só funciona numa instância única do backend — mesma ressalva já aceita hoje por {@code
 * TokenBlocklist} e {@code RateLimitingFilter}. Se escalar horizontalmente, precisa migrar pra um
 * mecanismo compartilhado (ex.: Redis pub/sub).
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class RealtimeNotificationRegistry {

  @org.springframework.beans.factory.annotation.Qualifier("integrationObjectMapper")
  private final ObjectMapper objectMapper;

  private final Map<Long, Set<WebSocketSession>> sessoesPorUsuario = new ConcurrentHashMap<>();

  public void registrar(Long usuarioId, WebSocketSession session) {
    sessoesPorUsuario.computeIfAbsent(usuarioId, id -> new CopyOnWriteArraySet<>()).add(session);
  }

  public void remover(Long usuarioId, WebSocketSession session) {
    Set<WebSocketSession> sessoes = sessoesPorUsuario.get(usuarioId);
    if (sessoes == null) {
      return;
    }
    sessoes.remove(session);
    if (sessoes.isEmpty()) {
      sessoesPorUsuario.remove(usuarioId);
    }
  }

  public void notificarDispositivoPareado(Long usuarioId) {
    enviar(usuarioId, new EventoDispositivoPareado());
  }

  /**
   * {@code status} é o NOME do estado da captura (ex.: {@code "PRONTA"}), repassado ao front como
   * veio: este módulo só transmite e não conhece o enum de {@code purchase}, dono do estado. A
   * conversão fica em quem produz o evento ({@code CapturaExtracaoAsyncService}).
   */
  public void notificarCapturaAtualizada(Long usuarioId, Long capturaId, String status) {
    enviar(usuarioId, new EventoCapturaAtualizada(capturaId, status));
  }

  /** Melhor esforço: se o PC não tem nenhuma conexão aberta agora, não há nada a notificar. */
  private void enviar(Long usuarioId, Object evento) {
    Set<WebSocketSession> sessoes = sessoesPorUsuario.get(usuarioId);
    if (sessoes == null || sessoes.isEmpty()) {
      return;
    }

    String payload;
    try {
      payload = objectMapper.writeValueAsString(evento);
    } catch (tools.jackson.core.JacksonException e) {
      log.warn(
          "Falha ao serializar evento realtime para usuarioId={}: {}", usuarioId, e.getMessage());
      return;
    }

    TextMessage mensagem = new TextMessage(payload);
    for (WebSocketSession session : sessoes) {
      try {
        synchronized (session) {
          if (session.isOpen()) {
            session.sendMessage(mensagem);
          }
        }
      } catch (IOException e) {
        log.debug(
            "Removendo sessão WebSocket de usuarioId={} após falha no envio: {}",
            usuarioId,
            e.getMessage());
        remover(usuarioId, session);
      }
    }
  }

  private record EventoDispositivoPareado(String type) {
    EventoDispositivoPareado() {
      this("dispositivo-pareado");
    }
  }

  private record EventoCapturaAtualizada(String type, Long capturaId, String status) {
    EventoCapturaAtualizada(Long capturaId, String status) {
      this("captura-atualizada", capturaId, status);
    }
  }
}
