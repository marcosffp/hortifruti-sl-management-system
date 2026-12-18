package com.hortifruti.sl.hortifruti.config.auth;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

/**
 * Reprodução controlada do P-01 (Etapa 5.1): as Server Actions do Next confirmavam a sessão com
 * {@code GET /auth/me} feito DE DENTRO do servidor Next. Para o backend, todo usuário chega com o
 * mesmo IP (o do servidor Next, sem {@code X-Forwarded-For} próprio de cada pessoa) e {@code
 * /auth/me} cai no limite padrão de 10/min por (IP, URI).
 *
 * <p>Estes testes não corrigem nada: documentam o comportamento do filtro que causava o problema e
 * o que o fluxo atual (chamadas do navegador, com o IP real de cada pessoa) faz de diferente.
 */
class RateLimitingSharedIpReproductionTest {

  private static int call(
      RateLimitingFilter filter, String remoteAddr, String forwardedFor, String uri)
      throws Exception {
    MockHttpServletRequest request = new MockHttpServletRequest("GET", uri);
    request.setRequestURI(uri);
    request.setRemoteAddr(remoteAddr);
    if (forwardedFor != null) {
      request.addHeader("X-Forwarded-For", forwardedFor);
    }
    MockHttpServletResponse response = new MockHttpServletResponse();
    filter.doFilter(request, response, new MockFilterChain());
    return response.getStatus();
  }

  @Test
  @DisplayName(
      "REPRODUÇÃO: 2 usuários legítimos atrás do mesmo IP de servidor esgotam juntos o /auth/me")
  void doisUsuariosNoMesmoIpDividemOLimite() throws Exception {
    RateLimitingFilter filter = new RateLimitingFilter();
    String ipDoServidorNext = "10.0.0.5";

    List<Integer> usuarioA = new ArrayList<>();
    List<Integer> usuarioB = new ArrayList<>();
    // Cada usuário digita um endereço: ~6 consultas de autocomplete, cada uma = 1 /auth/me.
    for (int i = 0; i < 6; i++) {
      usuarioA.add(call(filter, ipDoServidorNext, null, "/auth/me"));
      usuarioB.add(call(filter, ipDoServidorNext, null, "/auth/me"));
    }

    // Nenhum dos dois passou de 6 consultas, mas o conjunto passou de 10 e o limite é por IP.
    assertThat(usuarioA).as("usuário A (6 consultas)").contains(429);
    assertThat(usuarioB).as("usuário B (6 consultas)").contains(429);
    long bloqueadasLegitimas =
        usuarioA.stream().filter(s -> s == 429).count()
            + usuarioB.stream().filter(s -> s == 429).count();
    assertThat(bloqueadasLegitimas).isEqualTo(2);
  }

  @Test
  @DisplayName("Um único usuário legítimo, digitando rápido, já bate no 429 na 11ª consulta")
  void umUsuarioSozinhoEsgotaEm10Consultas() throws Exception {
    RateLimitingFilter filter = new RateLimitingFilter();
    int primeiroBloqueio = -1;
    for (int i = 1; i <= 15; i++) {
      if (call(filter, "10.0.0.5", null, "/auth/me") == 429 && primeiroBloqueio < 0) {
        primeiroBloqueio = i;
      }
    }
    assertThat(primeiroBloqueio).isEqualTo(11);
  }

  @Test
  @DisplayName(
      "Chamada do NAVEGADOR (pelo rewrite, com X-Forwarded-For do cliente): bucket por pessoa")
  void navegadorTemBucketPorIpDeCliente() throws Exception {
    RateLimitingFilter filter = new RateLimitingFilter();
    for (int i = 0; i < 10; i++) {
      assertThat(call(filter, "10.0.0.5", "203.0.113.10", "/auth/me")).isEqualTo(200);
    }
    assertThat(call(filter, "10.0.0.5", "203.0.113.10", "/auth/me")).isEqualTo(429);
    // Outra pessoa, mesmo proxy: bucket próprio, não é afetada.
    assertThat(call(filter, "10.0.0.5", "203.0.113.99", "/auth/me")).isEqualTo(200);
  }
}
