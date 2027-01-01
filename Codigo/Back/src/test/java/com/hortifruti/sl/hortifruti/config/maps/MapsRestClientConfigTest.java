package com.hortifruti.sl.hortifruti.config.maps;

import static org.assertj.core.api.Assertions.assertThat;

import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

/** O RestClient de mapas NÃO segue redirecionamento (proteção de SSRF). Só usa loopback. */
class MapsRestClientConfigTest {

  @Test
  void naoSegueRedirecionamento() throws Exception {
    AtomicInteger destinoAcessado = new AtomicInteger();
    HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.createContext(
        "/origem",
        ex -> {
          ex.getResponseHeaders().add("Location", "/destino-interno");
          ex.sendResponseHeaders(302, -1);
          ex.close();
        });
    server.createContext(
        "/destino-interno",
        ex -> {
          destinoAcessado.incrementAndGet();
          ex.sendResponseHeaders(200, -1);
          ex.close();
        });
    server.start();
    try {
      var r =
          new MapsRestClientConfig()
              .mapsRestClient()
              .get()
              .uri("http://127.0.0.1:" + server.getAddress().getPort() + "/origem")
              .retrieve()
              .toEntity(String.class);
      assertThat(r.getStatusCode().value()).isEqualTo(302);
      assertThat(r.getBody()).isNull();
      assertThat(destinoAcessado).hasValue(0);
    } finally {
      server.stop(0);
    }
  }

  @Test
  void prazosDeProducao() {
    assertThat(MapsRestClientConfig.CONNECT_TIMEOUT_MS).isEqualTo(3_000);
    assertThat(MapsRestClientConfig.READ_TIMEOUT_MS).isEqualTo(8_000);
  }
}
