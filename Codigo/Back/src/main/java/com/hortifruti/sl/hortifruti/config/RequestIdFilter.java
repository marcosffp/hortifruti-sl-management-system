package com.hortifruti.sl.hortifruti.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.UUID;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Atribui um identificador a CADA requisição, para correlacionar a resposta de erro ({@code
 * requestId}) com as linhas de log ({@code %X{requestId}}, ver {@code logging.pattern.level}).
 *
 * <p>O identificador é sempre gerado aqui: um {@code X-Request-Id} enviado pelo cliente é ignorado,
 * pois seria texto livre (injeção em log, colisão intencional de ids). Fica no {@link MDC} só
 * durante a requisição e é removido em {@code finally} — as threads do servidor são reutilizadas, e
 * um valor esquecido apareceria nos logs de outra requisição. Também fica como atributo da
 * requisição, porque o redispatch assíncrono ({@code CompletableFuture}) pode rodar em outra
 * thread, sem o MDC, e o tratador de erros ainda precisa dele.
 *
 * <p>Roda antes de toda a cadeia do Spring Security, para que também as falhas de autenticação
 * apareçam nos logs com o mesmo identificador.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class RequestIdFilter extends OncePerRequestFilter {

  public static final String MDC_KEY = "requestId";
  public static final String REQUEST_ATTRIBUTE = RequestIdFilter.class.getName() + ".REQUEST_ID";
  public static final String RESPONSE_HEADER = "X-Request-Id";

  /**
   * O redispatch de um {@code CompletableFuture} roda em outra thread do contêiner, com o MDC
   * vazio; filtrar também esse dispatch (e o de erro) repõe o requestId nos logs dessa fase.
   */
  @Override
  protected boolean shouldNotFilterAsyncDispatch() {
    return false;
  }

  @Override
  protected boolean shouldNotFilterErrorDispatch() {
    return false;
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
      throws ServletException, IOException {
    // No redispatch assíncrono/de erro o atributo já existe (só este filtro o grava, o cliente não
    // consegue defini-lo): reaproveita o MESMO id, para o log dessa fase sair com o requestId
    // certo.
    String requestId =
        request.getAttribute(REQUEST_ATTRIBUTE) instanceof String existing
            ? existing
            : UUID.randomUUID().toString();
    request.setAttribute(REQUEST_ATTRIBUTE, requestId);
    response.setHeader(RESPONSE_HEADER, requestId);
    MDC.put(MDC_KEY, requestId);
    try {
      filterChain.doFilter(request, response);
    } finally {
      MDC.remove(MDC_KEY);
    }
  }
}
