package com.hortifruti.sl.hortifruti.config.auth;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

/**
 * A chave do bucket inclui a URI. Um cliente que varia o caminho a cada requisição (/x/1, /x/2...)
 * criaria um bucket por requisição e esgotaria a memória antes do TTL de 10 min. Estes testes
 * provam que o número de buckets tem teto e que o IP que causa o excesso continua limitado.
 */
class RateLimitingFilterMemoryTest {

  private static int status(RateLimitingFilter filter, String ip, String uri) throws Exception {
    MockHttpServletRequest request = new MockHttpServletRequest("GET", uri);
    request.setRequestURI(uri);
    request.setRemoteAddr(ip);
    MockHttpServletResponse response = new MockHttpServletResponse();
    filter.doFilter(request, response, new MockFilterChain());
    return response.getStatus();
  }

  @Test
  @DisplayName("Caminhos distintos não fazem o mapa de buckets crescer além do teto")
  void numeroDeBucketsTemTeto() throws Exception {
    RateLimitingFilter filter = new RateLimitingFilter();
    int teto = RateLimitingFilter.MAX_BUCKETS;

    for (int i = 0; i < teto + 500; i++) {
      status(filter, "203.0.113." + (i % 200), "/varredura/" + i);
    }

    assertThat(filter.bucketCount()).isLessThanOrEqualTo(teto + 200);
  }

  @Test
  @DisplayName("Passado o teto, o IP que varia caminhos continua sendo limitado (10/min no total)")
  void ipAbusivoContinuaLimitado() throws Exception {
    RateLimitingFilter filter = new RateLimitingFilter();
    for (int i = 0; i < RateLimitingFilter.MAX_BUCKETS; i++) {
      status(filter, "198.51.100." + (i % 250), "/enche/" + i);
    }

    int bloqueadas = 0;
    for (int i = 0; i < 50; i++) {
      if (status(filter, "192.0.2.77", "/novo-caminho/" + i) == 429) {
        bloqueadas++;
      }
    }

    assertThat(bloqueadas)
        .as("requisições de 1 IP, 1 caminho novo cada")
        .isGreaterThanOrEqualTo(30);
  }

  @Test
  @DisplayName("Abaixo do teto nada muda: 10/min por IP e rota, 11ª = 429")
  void comportamentoNormalPreservado() throws Exception {
    RateLimitingFilter filter = new RateLimitingFilter();
    int ultimo = 0;
    for (int i = 0; i < 11; i++) {
      ultimo = status(filter, "192.0.2.10", "/clients");
    }
    assertThat(ultimo).isEqualTo(429);
    assertThat(status(filter, "192.0.2.10", "/products"))
        .as("outra rota, outro bucket")
        .isEqualTo(200);
  }
}
