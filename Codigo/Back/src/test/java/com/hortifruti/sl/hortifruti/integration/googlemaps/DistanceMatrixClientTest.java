package com.hortifruti.sl.hortifruti.integration.googlemaps;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.hortifruti.sl.hortifruti.exception.freight.DistanceException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * Distance Matrix simulado: parsing da resposta (válida, incompleta, malformada) e falha de rede.
 */
class DistanceMatrixClientTest {

  static final String PREFIXO = "Erro ao analisar a resposta da API de distância: ";

  RestClient.Builder builder = RestClient.builder();
  MockRestServiceServer server;
  DistanceMatrixClient client;

  @BeforeEach
  void setUp() {
    server = MockRestServiceServer.createServer(builder);
    client = new DistanceMatrixClient(builder.build());
    ReflectionTestUtils.setField(client, "apiKey", "CHAVE-TESTE");
  }

  private void responde(String corpo) {
    server.reset();
    server.expect(r -> {}).andRespond(withSuccess(corpo, MediaType.APPLICATION_JSON));
  }

  @Test
  @DisplayName("Resposta válida: devolve os textos de distância e duração; ignora campos extras")
  void respostaValida() {
    server
        .expect(
            r ->
                assertThat(r.getURI().getRawQuery())
                    .contains("origins=1.5,2.5")
                    .contains("destinations=3.5,4.5")
                    .contains("key=CHAVE-TESTE"))
        .andRespond(
            withSuccess(
                "{\"status\":\"OK\",\"rows\":[{\"elements\":[{\"status\":\"OK\",\"distance\":{\"text\":\"12,3 km\",\"value\":12300},\"duration\":{\"text\":\"25 min\",\"value\":1500}}]}]}",
                MediaType.APPLICATION_JSON));

    var r = client.getDistance(1.5, 2.5, 3.5, 4.5);

    assertThat(r.distance()).isEqualTo("12,3 km");
    assertThat(r.duration()).isEqualTo("25 min");
    server.verify();
  }

  @Test
  @DisplayName("Rows/elements vazios, campos ausentes, nulos ou não textuais: DistanceException")
  void respostasIncompletas() {
    String[] corpos = {
      "{}",
      "{\"rows\":[]}",
      "{\"rows\":[{}]}",
      "{\"rows\":[{\"elements\":[]}]}",
      "{\"rows\":[{\"elements\":[{\"status\":\"ZERO_RESULTS\"}]}]}",
      "{\"rows\":[{\"elements\":[{\"distance\":{\"text\":\"1 km\"}}]}]}",
      "{\"rows\":[{\"elements\":[{\"distance\":{\"text\":null},\"duration\":{\"text\":\"1 min\"}}]}]}",
      "{\"rows\":[{\"elements\":[{\"distance\":{\"text\":12},\"duration\":{\"text\":\"1 min\"}}]}]}",
      "{\"rows\":\"x\"}",
    };
    for (String corpo : corpos) {
      responde(corpo);
      assertThatThrownBy(() -> client.getDistance(0, 0, 1, 1))
          .as(corpo)
          .isInstanceOf(DistanceException.class)
          .hasMessageStartingWith(PREFIXO);
    }
  }

  @Test
  @DisplayName("Corpo malformado ou vazio: DistanceException com o prefixo padrão")
  void corposInvalidos() {
    for (String corpo : new String[] {"{\"rows\":[", "<html>", "[]", "null"}) {
      responde(corpo);
      assertThatThrownBy(() -> client.getDistance(0, 0, 1, 1))
          .as(corpo)
          .isInstanceOf(DistanceException.class)
          .hasMessageStartingWith(PREFIXO);
    }
  }

  @Test
  @DisplayName("Erro HTTP: propaga a exceção do cliente HTTP (não vira DistanceException)")
  void erroHttpPropaga() {
    server.expect(r -> {}).andRespond(withServerError());
    assertThatThrownBy(() -> client.getDistance(0, 0, 1, 1))
        .isInstanceOf(RestClientException.class);
  }
}
