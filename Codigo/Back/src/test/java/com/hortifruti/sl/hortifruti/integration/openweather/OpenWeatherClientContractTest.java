package com.hortifruti.sl.hortifruti.integration.openweather;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.hortifruti.sl.hortifruti.exception.climate.WeatherApiException;
import java.io.IOException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestTemplate;

/** Contrato da previsão do tempo (OpenWeather) contra servidor simulado. */
class OpenWeatherClientContractTest {

  private static final String URL =
      "https://weather.test/forecast?q=Belo+Horizonte&appid=SEGREDO&units=metric&lang=pt_br";

  MockRestServiceServer server;
  OpenWeatherClient client;

  @BeforeEach
  void setUp() {
    RestTemplate restTemplate = new RestTemplate();
    server = MockRestServiceServer.bindTo(restTemplate).build();
    client = new OpenWeatherClient(restTemplate);
    ReflectionTestUtils.setField(client, "apiKey", "SEGREDO");
    ReflectionTestUtils.setField(client, "city", "Belo Horizonte");
    ReflectionTestUtils.setField(client, "units", "metric");
    ReflectionTestUtils.setField(client, "lang", "pt_br");
    ReflectionTestUtils.setField(client, "forecastUrl", "https://weather.test/forecast");
  }

  @Test
  @DisplayName("GET com cidade (espaço vira +), appid, units e lang; corpo convertido em Map")
  void requisicao() throws WeatherApiException {
    server
        .expect(requestTo(URL))
        .andExpect(method(HttpMethod.GET))
        .andRespond(withSuccess("{\"cnt\":40,\"list\":[]}", MediaType.APPLICATION_JSON));

    assertThat(client.fetch5DayForecast()).containsEntry("cnt", 40);
    server.verify();
  }

  @Test
  @DisplayName("resposta nula: WeatherApiException")
  void respostaNula() {
    server.expect(requestTo(URL)).andRespond(withStatus(HttpStatus.OK));
    assertThatThrownBy(() -> client.fetch5DayForecast())
        .isInstanceOf(WeatherApiException.class)
        .hasMessage("Resposta nula da API OpenWeather");
  }

  @Test
  @DisplayName("erro HTTP/rede: WeatherApiException sem vazar a chave da API; causa preservada")
  void erroNaoVazaChave() {
    server.expect(requestTo(URL)).andRespond(withStatus(HttpStatus.UNAUTHORIZED).body("x"));
    assertThatThrownBy(() -> client.fetch5DayForecast())
        .isInstanceOf(WeatherApiException.class)
        .hasMessageStartingWith("Falha ao buscar dados do clima: ")
        .satisfies(e -> assertThat(e.getMessage()).doesNotContain("SEGREDO"))
        .hasCauseInstanceOf(org.springframework.web.client.RestClientException.class);

    server.reset();
    server.expect(requestTo(URL)).andRespond(withException(new IOException("timeout")));
    assertThatThrownBy(() -> client.fetch5DayForecast())
        .isInstanceOf(WeatherApiException.class)
        .satisfies(e -> assertThat(e.getMessage()).doesNotContain("SEGREDO"));
  }
}
