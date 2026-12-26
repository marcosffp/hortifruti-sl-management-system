package com.hortifruti.sl.hortifruti.config.maps;

import static org.assertj.core.api.Assertions.assertThat;

import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.web.client.RestTemplate;

/** O RestTemplate de mapas NÃO segue redirecionamento (proteção de SSRF). Só usa loopback. */
class MapsRestTemplateConfigTest {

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
          byte[] corpo = "SEGREDO-INTERNO".getBytes();
          ex.sendResponseHeaders(200, corpo.length);
          ex.getResponseBody().write(corpo);
          ex.close();
        });
    server.start();
    try {
      RestTemplate rest = new MapsRestTemplateConfig().mapsRestTemplate();
      ResponseEntity<String> r =
          rest.exchange(
              "http://127.0.0.1:" + server.getAddress().getPort() + "/origem",
              HttpMethod.GET,
              null,
              String.class);

      assertThat(r.getStatusCode().value()).isEqualTo(302);
      assertThat(r.getBody()).isNull();
      assertThat(destinoAcessado).hasValue(0);
    } finally {
      server.stop(0);
    }
  }
}
