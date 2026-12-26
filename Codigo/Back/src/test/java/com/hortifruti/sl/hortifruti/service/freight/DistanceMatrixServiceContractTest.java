package com.hortifruti.sl.hortifruti.service.freight;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.hortifruti.sl.hortifruti.dto.freight.DistanceFreightResponse;
import com.hortifruti.sl.hortifruti.dto.freight.DistanceResponse;
import com.hortifruti.sl.hortifruti.dto.freight.FreightCalculationRequest;
import com.hortifruti.sl.hortifruti.dto.freight.Location;
import com.hortifruti.sl.hortifruti.dto.freight.LocationRequest;
import com.hortifruti.sl.hortifruti.exception.freight.DistanceException;
import java.io.IOException;
import java.math.BigDecimal;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;

/**
 * Contrato da Distance Matrix (Google Maps) contra servidor simulado — nenhuma chamada real.
 * Escrito antes da extração do cliente HTTP para {@code integration.googlemaps}.
 */
class DistanceMatrixServiceContractTest {

  private static final String URL =
      "https://maps.googleapis.com/maps/api/distancematrix/json"
          + "?origins=-19.9,-43.9&destinations=-19.8,-43.8&key=CHAVE";
  private static final String OK =
      "{\"rows\":[{\"elements\":[{\"distance\":{\"text\":\"12,5 km\"},"
          + "\"duration\":{\"text\":\"25 mins\"}}]}]}";

  MockRestServiceServer server;
  FreightService freight = mock(FreightService.class);
  DistanceMatrixService service;

  @BeforeEach
  void setUp() {
    RestTemplate restTemplate = new RestTemplate();
    server = MockRestServiceServer.bindTo(restTemplate).build();
    service = DistanceTestSupport.newService(freight, restTemplate, "CHAVE");
  }

  @Test
  @DisplayName("GET com origins/destinations (lat,lng) e key; devolve texto de distância e duração")
  void getDistance() {
    server
        .expect(requestTo(URL))
        .andExpect(method(HttpMethod.GET))
        .andRespond(withSuccess(OK, MediaType.APPLICATION_JSON));

    DistanceResponse r = service.getDistance(-19.9, -43.9, -19.8, -43.8);

    assertThat(r.distance()).isEqualTo("12,5 km");
    assertThat(r.duration()).isEqualTo("25 mins");
    server.verify();
  }

  @Test
  @DisplayName("frete: só os números (vírgula vira ponto) vão para o cálculo")
  void calculaFrete() {
    server.expect(requestTo(URL)).andRespond(withSuccess(OK, MediaType.APPLICATION_JSON));
    when(freight.calculateFreight(any())).thenReturn(new BigDecimal("33.00"));

    DistanceFreightResponse r =
        service.calculateDistanceAndFreight(
            new LocationRequest(new Location(-19.9, -43.9), new Location(-19.8, -43.8)));

    ArgumentCaptor<FreightCalculationRequest> captor =
        ArgumentCaptor.forClass(FreightCalculationRequest.class);
    Mockito.verify(freight).calculateFreight(captor.capture());
    assertThat(captor.getValue().distanceKm()).isEqualTo("12.5");
    assertThat(captor.getValue().estimatedTimeMinutes()).isEqualTo("25");
    assertThat(r.freight()).isEqualByComparingTo("33.00");
    assertThat(r.distance()).isEqualTo("12,5 km");
  }

  @Test
  @DisplayName(
      "resposta inválida (vazia, sem rows, JSON quebrado): DistanceException 'Erro ao analisar...'")
  void respostasInvalidas() {
    for (String body : new String[] {"{}", "{quebrado", "{\"rows\":[]}"}) {
      server.reset();
      server.expect(requestTo(URL)).andRespond(withSuccess(body, MediaType.APPLICATION_JSON));
      assertThatThrownBy(() -> service.getDistance(-19.9, -43.9, -19.8, -43.8))
          .isInstanceOf(DistanceException.class)
          .hasMessageStartingWith("Erro ao analisar a resposta da API de distância: ");
    }
  }

  @Test
  @DisplayName(
      "erro HTTP e timeout propagam como RestClientException (comportamento atual, sem tradução)")
  void falhasDeTransporte() {
    server.expect(requestTo(URL)).andRespond(withStatus(HttpStatus.FORBIDDEN));
    assertThatThrownBy(() -> service.getDistance(-19.9, -43.9, -19.8, -43.8))
        .isInstanceOf(RestClientException.class);

    server.reset();
    server.expect(requestTo(URL)).andRespond(withException(new IOException("t")));
    assertThatThrownBy(() -> service.getDistance(-19.9, -43.9, -19.8, -43.8))
        .isInstanceOf(RestClientException.class);
  }
}
