package com.hortifruti.sl.hortifruti.integration.maps;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.hortifruti.sl.hortifruti.exception.maps.MapsProviderException;
import java.util.Locale;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

/**
 * OSRM simulado: URL, cabeçalho, parsing defensivo, falhas e troca de servidor por configuração.
 */
class OsrmClientTest {

  RestClient.Builder builder = RestClient.builder();
  RestClient rest;
  MockRestServiceServer server;
  Locale original = Locale.getDefault();

  @BeforeEach
  void setUp() {
    server = MockRestServiceServer.createServer(builder);
    rest = builder.build();
  }

  @AfterEach
  void restaura() {
    Locale.setDefault(original);
  }

  @Test
  @DisplayName(
      "URL no formato lng,lat;lng,lat com ponto decimal (mesmo com locale pt-BR) e User-Agent")
  void urlEHeader() {
    Locale.setDefault(Locale.forLanguageTag("pt-BR"));
    OsrmClient client = new OsrmClient(rest, "https://osrm.exemplo.invalid/", "ua-teste");
    server
        .expect(
            r -> {
              assertThat(r.getURI().getHost()).isEqualTo("osrm.exemplo.invalid");
              assertThat(r.getURI().getPath())
                  .isEqualTo("/route/v1/driving/0.250000,0.500000;0.750000,1.000000");
              assertThat(r.getURI().getQuery()).isEqualTo("overview=full&geometries=geojson");
            })
        .andExpect(header(HttpHeaders.USER_AGENT, "ua-teste"))
        .andRespond(
            withSuccess(
                "{\"routes\":[{\"geometry\":{\"coordinates\":[[0.25,0.5],[0.75,1.0]]}}]}",
                MediaType.APPLICATION_JSON));

    var pontos = client.route(0.5, 0.25, 1.0, 0.75);

    assertThat(pontos).hasSize(2);
    assertThat(pontos.get(0).lat()).isEqualTo(0.5);
    assertThat(pontos.get(0).lng()).isEqualTo(0.25);
    server.verify();
  }

  @Test
  @DisplayName(
      "OSRM_BASE_URL vazia (variável presente sem valor): usa o servidor padrão, não uma URL quebrada")
  void baseUrlVazia() {
    OsrmClient client = new OsrmClient(rest, "  ", "ua");
    server
        .expect(r -> assertThat(r.getURI().getHost()).isEqualTo("router.project-osrm.org"))
        .andRespond(withSuccess("{\"routes\":[]}", MediaType.APPLICATION_JSON));
    assertThat(client.route(0, 0, 1, 1)).isEmpty();
    server.verify();
  }

  @Test
  @DisplayName("Resposta sem rota, malformada, fora da faixa ou gigante: lista vazia (nunca lixo)")
  void respostasInvalidas() {
    OsrmClient client = new OsrmClient(rest, "https://osrm.exemplo.invalid", "ua");
    String[] corpos = {
      "{\"routes\":[]}",
      "{}",
      "{\"routes\":[{}]}",
      "{\"routes\":[{\"geometry\":{\"coordinates\":\"x\"}}]}",
      "{\"routes\":[{\"geometry\":{\"coordinates\":[[999,999]]}}]}",
      "{\"routes\":[{\"geometry\":{\"coordinates\":[[1]]}}]}",
    };
    for (String corpo : corpos) {
      server.reset();
      server.expect(r -> {}).andRespond(withSuccess(corpo, MediaType.APPLICATION_JSON));
      assertThat(client.route(0, 0, 1, 1)).as(corpo).isEmpty();
    }
  }

  @Test
  @DisplayName("Servidor fora do ar ou corpo que não é JSON: MapsProviderException genérica")
  void falhas() {
    OsrmClient client = new OsrmClient(rest, "https://osrm.exemplo.invalid", "ua");
    server.expect(r -> {}).andRespond(withServerError());
    assertThatThrownBy(() -> client.route(0, 0, 1, 1)).isInstanceOf(MapsProviderException.class);

    server.reset();
    server.expect(r -> {}).andRespond(withSuccess("<html>erro</html>", MediaType.TEXT_HTML));
    assertThatThrownBy(() -> client.route(0, 0, 1, 1))
        .isInstanceOf(MapsProviderException.class)
        .hasMessageNotContaining("html");
  }

  @Test
  @DisplayName(
      "Ponto com altitude e coordenada em texto numérico são aceitos; ordem lng,lat mantida")
  void pontosComAltitudeETextoNumerico() {
    OsrmClient client = new OsrmClient(rest, "https://osrm.exemplo.invalid", "ua");
    server
        .expect(r -> {})
        .andRespond(
            withSuccess(
                "{\"routes\":[{\"geometry\":{\"coordinates\":[[0.25,0.5,10.0],[\"0.75\",\"1.0\"]]}}]}",
                MediaType.APPLICATION_JSON));

    var pontos = client.route(0, 0, 1, 1);

    assertThat(pontos).hasSize(2);
    assertThat(pontos.get(1).lng()).isEqualTo(0.75);
    assertThat(pontos.get(1).lat()).isEqualTo(1.0);
  }

  @Test
  @DisplayName(
      "Coordenada nula/não numérica, raiz que não é objeto, JSON truncado ou 4xx: MapsProviderException")
  void corposQueDevemFalhar() {
    OsrmClient client = new OsrmClient(rest, "https://osrm.exemplo.invalid", "ua");
    String[] corpos = {
      "{\"routes\":[{\"geometry\":{\"coordinates\":[[null,null]]}}]}",
      "{\"routes\":[{\"geometry\":{\"coordinates\":[[true,false]]}}]}",
      "{\"routes\":[{\"geometry\":{\"coordinates\":[[\"abc\",\"def\"]]}}]}",
      "{\"routes\":[1]}",
      "[]",
      "null",
      "{\"routes\":[",
    };
    for (String corpo : corpos) {
      server.reset();
      server.expect(r -> {}).andRespond(withSuccess(corpo, MediaType.APPLICATION_JSON));
      assertThatThrownBy(() -> client.route(0, 0, 1, 1))
          .as(corpo)
          .isInstanceOf(MapsProviderException.class);
    }
    server.reset();
    server.expect(r -> {}).andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS));
    assertThatThrownBy(() -> client.route(0, 0, 1, 1)).isInstanceOf(MapsProviderException.class);
  }

  @Test
  @DisplayName("Mais de MAX_POINTS pontos: lista vazia")
  void rotaGiganteDescartada() {
    OsrmClient client = new OsrmClient(rest, "https://osrm.exemplo.invalid", "ua");
    StringBuilder b = new StringBuilder("{\"routes\":[{\"geometry\":{\"coordinates\":[");
    for (int i = 0; i <= OsrmClient.MAX_POINTS; i++) {
      b.append(i == 0 ? "" : ",").append("[0,0]");
    }
    b.append("]}}]}");
    server.expect(r -> {}).andRespond(withSuccess(b.toString(), MediaType.APPLICATION_JSON));
    assertThat(client.route(0, 0, 1, 1)).isEmpty();
  }
}
