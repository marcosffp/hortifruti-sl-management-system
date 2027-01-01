package com.hortifruti.sl.hortifruti.integration.maps;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.hortifruti.sl.hortifruti.exception.maps.MapsProviderException;
import java.net.URI;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

/**
 * Cliente do Google Places com o servidor SIMULADO (MockRestServiceServer): sem rede e sem chave
 * real.
 */
class PlacesClientTest {

  static final String CHAVE = "CHAVE-CANARIO-NAO-VAZAR";

  RestClient.Builder builder = RestClient.builder();
  RestClient rest;
  MockRestServiceServer server;
  PlacesClient client;

  @BeforeEach
  void setUp() {
    server = MockRestServiceServer.createServer(builder);
    rest = builder.build();
    client = new PlacesClient(rest, "", CHAVE);
  }

  @Test
  @DisplayName("Autocomplete: host fixo, entrada codificada, chave enviada uma única vez")
  void autocompleteUrl() {
    server
        .expect(
            r -> {
              URI uri = r.getURI();
              assertThat(uri.getHost()).isEqualTo("maps.googleapis.com");
              assertThat(uri.getScheme()).isEqualTo("https");
              assertThat(uri.getRawQuery()).contains("input=Rua%20%26key%3Doutra");
              assertThat(uri.getRawQuery().split("key=", -1)).as("só a chave real").hasSize(2);
            })
        .andRespond(withSuccess("{\"status\":\"ZERO_RESULTS\"}", MediaType.APPLICATION_JSON));
    assertThat(client.autocomplete("Rua &key=outra")).isEmpty();
  }

  @Test
  @DisplayName("Autocomplete: devolve só description e place_id; descarta item malformado")
  void autocompleteParse() {
    server
        .expect(method(HttpMethod.GET))
        .andRespond(
            withSuccess(
                "{\"status\":\"OK\",\"predictions\":[{\"description\":\"A\",\"place_id\":\"p1\",\"extra\":\"x\"},{\"description\":\"sem id\"},null]}",
                MediaType.APPLICATION_JSON));
    assertThat(client.autocomplete("Rua A"))
        .singleElement()
        .satisfies(
            p -> {
              assertThat(p.description()).isEqualTo("A");
              assertThat(p.placeId()).isEqualTo("p1");
            });
  }

  @Test
  @DisplayName(
      "Status de erro do Google e falha de rede: MapsProviderException genérica, sem a chave")
  void falhas() {
    server
        .expect(requestTo(org.hamcrest.Matchers.containsString("autocomplete")))
        .andRespond(
            withSuccess(
                "{\"status\":\"REQUEST_DENIED\",\"error_message\":\"A chave key="
                    + CHAVE
                    + " nao autorizada\"}",
                MediaType.APPLICATION_JSON));
    assertThatThrownBy(() -> client.autocomplete("Rua A"))
        .isInstanceOf(MapsProviderException.class)
        .hasMessageNotContaining(CHAVE);

    server.reset();
    server.expect(method(HttpMethod.GET)).andRespond(withServerError());
    assertThatThrownBy(() -> client.autocomplete("Rua A"))
        .isInstanceOf(MapsProviderException.class)
        .hasMessageNotContaining(CHAVE)
        .hasNoCause(); // a exceção original (com a URL e a chave) não é propagada
  }

  @Test
  @DisplayName("Detalhes: extrai rua, bairro, cidade, estado e coordenadas")
  void detalhes() {
    server
        .expect(
            r ->
                assertThat(r.getURI().getRawQuery())
                    .contains("place_id=ChIJ_abc-1")
                    .contains("fields=address_components"))
        .andRespond(
            withSuccess(
                "{\"status\":\"OK\",\"result\":{\"formatted_address\":\"Rua A, 10 - Centro\",\"address_components\":["
                    + "{\"long_name\":\"Rua A\",\"short_name\":\"Rua A\",\"types\":[\"route\"]},"
                    + "{\"long_name\":\"Centro\",\"short_name\":\"Centro\",\"types\":[\"sublocality_level_1\"]},"
                    + "{\"long_name\":\"Cidade Fictícia\",\"short_name\":\"CF\",\"types\":[\"administrative_area_level_2\"]},"
                    + "{\"long_name\":\"Minas Gerais\",\"short_name\":\"MG\",\"types\":[\"administrative_area_level_1\"]}],"
                    + "\"geometry\":{\"location\":{\"lat\":0.5,\"lng\":0.25}}}}",
                MediaType.APPLICATION_JSON));
    var d = client.details("ChIJ_abc-1");
    assertThat(d.rua()).isEqualTo("Rua A");
    assertThat(d.bairro()).isEqualTo("Centro");
    assertThat(d.cidade()).isEqualTo("Cidade Fictícia");
    assertThat(d.estado()).isEqualTo("MG");
    assertThat(d.coordenadas().lat()).isEqualTo(0.5);
    assertThat(d.googleMapsUrl()).startsWith("https://www.google.com/maps/search/?api=1&query=");
    assertThat(d.googleMapsUrl()).doesNotContain(CHAVE);
  }

  @Test
  @DisplayName("Chave própria do Places tem precedência sobre a chave do Distance Matrix")
  void chaveProprioDoPlaces() {
    PlacesClient proprio = new PlacesClient(rest, "CHAVE-PLACES", CHAVE);
    server
        .expect(
            r ->
                assertThat(r.getURI().getRawQuery())
                    .contains("key=CHAVE-PLACES")
                    .doesNotContain(CHAVE))
        .andRespond(withSuccess("{\"status\":\"ZERO_RESULTS\"}", MediaType.APPLICATION_JSON));
    proprio.autocomplete("Rua A");
    server.verify();
  }

  @Test
  @DisplayName("Sem chave configurada: falha fechada, sem chamar a rede")
  void semChave() {
    PlacesClient semChave = new PlacesClient(rest, "", "");
    assertThatThrownBy(() -> semChave.autocomplete("Rua A"))
        .isInstanceOf(MapsProviderException.class);
    server.verify(); // nenhuma requisição esperada nem feita
  }

  @Test
  @DisplayName("Autocomplete: valores nulos, predictions vazio ou que não é array e status ausente")
  void autocompleteValoresNulosEVazios() {
    server
        .expect(method(HttpMethod.GET))
        .andRespond(
            withSuccess(
                "{\"status\":\"OK\",\"predictions\":[{\"description\":null,\"place_id\":\"p1\"},{\"description\":\"B\",\"place_id\":null},{\"description\":\"C\",\"place_id\":\"p3\"}]}",
                MediaType.APPLICATION_JSON));
    assertThat(client.autocomplete("Rua"))
        .singleElement()
        .satisfies(p -> assertThat(p.placeId()).isEqualTo("p3"));

    server.reset();
    server
        .expect(method(HttpMethod.GET))
        .andRespond(
            withSuccess("{\"status\":\"OK\",\"predictions\":[]}", MediaType.APPLICATION_JSON));
    assertThat(client.autocomplete("Rua")).isEmpty();

    server.reset();
    server
        .expect(method(HttpMethod.GET))
        .andRespond(
            withSuccess("{\"status\":\"OK\",\"predictions\":\"x\"}", MediaType.APPLICATION_JSON));
    assertThat(client.autocomplete("Rua")).isEmpty();

    server.reset();
    server.expect(method(HttpMethod.GET)).andRespond(withSuccess("{}", MediaType.APPLICATION_JSON));
    assertThatThrownBy(() -> client.autocomplete("Rua")).isInstanceOf(MapsProviderException.class);
  }

  @Test
  @DisplayName("Corpo malformado, raiz que não é objeto ou array: MapsProviderException genérica")
  void corposInvalidos() {
    for (String corpo : new String[] {"{\"status\":", "[]", "null", "texto"}) {
      server.reset();
      server
          .expect(method(HttpMethod.GET))
          .andRespond(withSuccess(corpo, MediaType.APPLICATION_JSON));
      assertThatThrownBy(() -> client.autocomplete("Rua"))
          .as(corpo)
          .isInstanceOf(MapsProviderException.class)
          .hasNoCause();
    }
  }

  @Test
  @DisplayName(
      "Detalhes: sem geometria, componentes incompletos e coordenadas nulas viram campos nulos")
  void detalhesIncompletos() {
    server
        .expect(method(HttpMethod.GET))
        .andRespond(
            withSuccess(
                "{\"status\":\"OK\",\"result\":{\"address_components\":[{\"long_name\":\"X\"},{\"types\":[\"route\"]},null],\"geometry\":{\"location\":{\"lat\":null,\"lng\":1.0}}}}",
                MediaType.APPLICATION_JSON));
    var d = client.details("p1");
    assertThat(d.rua()).isNull();
    assertThat(d.coordenadas()).isNull();
    assertThat(d.googleMapsUrl()).isNull();
  }

  @Test
  @DisplayName("Detalhes: result ausente/nulo ou coordenada não numérica: MapsProviderException")
  void detalhesInvalidos() {
    String[] corpos = {
      "{\"status\":\"OK\"}",
      "{\"status\":\"OK\",\"result\":null}",
      "{\"status\":\"OK\",\"result\":{\"geometry\":{\"location\":{\"lat\":\"x\",\"lng\":1.0}}}}",
    };
    for (String corpo : corpos) {
      server.reset();
      server
          .expect(method(HttpMethod.GET))
          .andRespond(withSuccess(corpo, MediaType.APPLICATION_JSON));
      assertThatThrownBy(() -> client.details("p1"))
          .as(corpo)
          .isInstanceOf(MapsProviderException.class);
    }
  }
}
