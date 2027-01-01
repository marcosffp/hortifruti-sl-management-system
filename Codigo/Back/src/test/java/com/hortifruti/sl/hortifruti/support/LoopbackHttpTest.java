package com.hortifruti.sl.hortifruti.support;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.hortifruti.sl.hortifruti.support.LoopbackHttp.Falha;
import com.hortifruti.sl.hortifruti.support.RecordingHttpServer.Resposta;
import java.net.ConnectException;
import java.net.Socket;
import java.util.List;
import org.apache.hc.client5.http.classic.methods.HttpGet;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * O suporte de teste da B0 não deixa recursos abertos e só usa prazo curto no cenário de timeout.
 */
class LoopbackHttpTest {

  @Test
  @DisplayName("close() derruba o servidor e FECHA o cliente Apache criado (pool desligado)")
  @SuppressWarnings("unchecked")
  void closeLiberaServidorEClienteApache() throws Exception {
    LoopbackHttp lb = new LoopbackHttp(true);
    int porta = lb.servidor().porta();
    var rest = lb.restClient(Resposta.json(200, "{}"));
    assertThat(
            rest.get()
                .uri("http://exemplo.test/x")
                .retrieve()
                .toBodilessEntity()
                .getStatusCode()
                .value())
        .isEqualTo(200);
    List<CloseableHttpClient> clientes =
        (List<CloseableHttpClient>) ReflectionTestUtils.getField(lb, "clientesApache");
    assertThat(clientes).hasSize(1);
    CloseableHttpClient apache = clientes.get(0);

    lb.close();

    // servidor encerrado: ninguém atende mais na porta
    assertThatThrownBy(() -> new Socket("localhost", porta).close())
        .isInstanceOf(ConnectException.class);
    // cliente fechado: o gerenciador de conexões foi desligado (não é só "conexão recusada")
    assertThatThrownBy(() -> apache.execute(new HttpGet("http://localhost:" + porta + "/"), r -> 0))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("shut down");
    assertThat(ReflectionTestUtils.getField(lb, "clientesApache")).isEqualTo(List.of());
  }

  @Test
  @DisplayName(
      "Cenário normal tolera resposta lenta (600 ms > 150 ms); só READ_TIMEOUT usa o prazo curto")
  void prazoCurtoSoNoCenarioDeTimeout() throws Exception {
    try (LoopbackHttp lb = new LoopbackHttp()) {
      var lento =
          lb.restClient(
              r -> {
                try {
                  Thread.sleep(600);
                } catch (InterruptedException e) {
                  Thread.currentThread().interrupt();
                }
                return Resposta.json(200, "{}");
              });
      assertThat(
              lento
                  .get()
                  .uri("http://exemplo.test/x")
                  .retrieve()
                  .toBodilessEntity()
                  .getStatusCode()
                  .value())
          .isEqualTo(200);
    }
    try (LoopbackHttp lb = new LoopbackHttp()) {
      var timeout = lb.restClient(Falha.READ_TIMEOUT);
      assertThatThrownBy(
              () -> timeout.get().uri("http://exemplo.test/x").retrieve().toBodilessEntity())
          .hasRootCauseInstanceOf(java.net.SocketTimeoutException.class);
    }
  }
}
