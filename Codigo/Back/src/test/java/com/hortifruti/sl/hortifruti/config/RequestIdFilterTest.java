package com.hortifruti.sl.hortifruti.config;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.servlet.FilterChain;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class RequestIdFilterTest {

  private final RequestIdFilter filter = new RequestIdFilter();

  @Test
  @DisplayName("Gera um UUID por requisição, no MDC durante a cadeia, no header e no request")
  void geraEExpoe() throws Exception {
    MockHttpServletRequest request = new MockHttpServletRequest("GET", "/x");
    MockHttpServletResponse response = new MockHttpServletResponse();
    List<String> vistoNaCadeia = new ArrayList<>();
    FilterChain chain = (req, res) -> vistoNaCadeia.add(MDC.get(RequestIdFilter.MDC_KEY));

    filter.doFilter(request, response, chain);

    String id = response.getHeader(RequestIdFilter.RESPONSE_HEADER);
    assertThat(UUID.fromString(id)).isNotNull();
    assertThat(vistoNaCadeia).containsExactly(id);
    assertThat(request.getAttribute(RequestIdFilter.REQUEST_ATTRIBUTE)).isEqualTo(id);
  }

  @Test
  @DisplayName(
      "Remove o MDC ao final, inclusive quando a cadeia lança exceção (threads reutilizadas)")
  void limpaOMdc() {
    MockHttpServletRequest request = new MockHttpServletRequest("GET", "/x");
    FilterChain falha =
        (req, res) -> {
          throw new IllegalStateException("boom");
        };

    try {
      filter.doFilter(request, new MockHttpServletResponse(), falha);
    } catch (Exception ignorado) {
      // esperado
    }

    assertThat(MDC.get(RequestIdFilter.MDC_KEY)).isNull();
  }

  @Test
  @DisplayName("Não confia em X-Request-Id enviado pelo cliente")
  void ignoraHeaderDoCliente() throws Exception {
    MockHttpServletRequest request = new MockHttpServletRequest("GET", "/x");
    request.addHeader("X-Request-Id", "forjado\r\nINJECAO");
    MockHttpServletResponse response = new MockHttpServletResponse();

    filter.doFilter(request, response, (req, res) -> {});

    assertThat(response.getHeader("X-Request-Id"))
        .doesNotContain("forjado")
        .doesNotContain("INJECAO");
  }

  @Test
  @DisplayName("Requisições consecutivas recebem ids diferentes")
  void idsDistintos() throws Exception {
    MockHttpServletResponse a = new MockHttpServletResponse();
    MockHttpServletResponse b = new MockHttpServletResponse();
    filter.doFilter(new MockHttpServletRequest(), a, (req, res) -> {});
    filter.doFilter(new MockHttpServletRequest(), b, (req, res) -> {});
    assertThat(a.getHeader("X-Request-Id")).isNotEqualTo(b.getHeader("X-Request-Id"));
  }

  @Test
  @DisplayName("Redispatch assíncrono: o filtro roda de novo, repõe o MDC e mantém o MESMO id")
  void redispatchAssincronoReusaOId() throws Exception {
    RequestIdFilter filter = new RequestIdFilter();
    MockHttpServletRequest request = new MockHttpServletRequest("GET", "/x");
    MockHttpServletResponse response = new MockHttpServletResponse();
    filter.doFilter(request, response, (req, res) -> {});
    String original = (String) request.getAttribute(RequestIdFilter.REQUEST_ATTRIBUTE);

    // Outra thread do contêiner: MDC vazio, mesma requisição, dispatch ASYNC.
    MDC.clear();
    request.setDispatcherType(jakarta.servlet.DispatcherType.ASYNC);
    request.setAsyncSupported(true);
    request.startAsync();
    List<String> vistoNoRedispatch = new ArrayList<>();
    MockHttpServletResponse redispatch = new MockHttpServletResponse();
    filter.doFilter(
        request, redispatch, (req, res) -> vistoNoRedispatch.add(MDC.get(RequestIdFilter.MDC_KEY)));

    assertThat(vistoNoRedispatch).containsExactly(original);
    assertThat(redispatch.getHeader(RequestIdFilter.RESPONSE_HEADER)).isEqualTo(original);
    assertThat(MDC.get(RequestIdFilter.MDC_KEY)).as("limpo após o redispatch").isNull();
  }

  @Test
  @DisplayName("Atributo da requisição NÃO vem do cliente: header X-Request-Id continua ignorado")
  void atributoNaoVemDeHeader() throws Exception {
    RequestIdFilter filter = new RequestIdFilter();
    MockHttpServletRequest request = new MockHttpServletRequest("GET", "/x");
    request.addHeader("X-Request-Id", "forjado\ninjecao-de-log");
    MockHttpServletResponse response = new MockHttpServletResponse();
    filter.doFilter(request, response, (req, res) -> {});
    assertThat(response.getHeader(RequestIdFilter.RESPONSE_HEADER))
        .doesNotContain("forjado")
        .matches("[0-9a-f-]{36}");
  }
}
