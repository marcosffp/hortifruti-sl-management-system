package com.hortifruti.sl.hortifruti.integration.googlemaps;

import com.hortifruti.sl.hortifruti.config.http.LegacyAccept;
import com.hortifruti.sl.hortifruti.dto.freight.DistanceResponse;
import com.hortifruti.sl.hortifruti.exception.freight.DistanceException;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriComponentsBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Cliente da Distance Matrix API do Google Maps: monta a URL (origem/destino/chave), faz o GET e
 * converte a resposta no resultado interno ({@link DistanceResponse}, texto de distância e
 * duração). Falhas de transporte propagam como as exceções do {@link RestClient}; resposta fora do
 * formato esperado vira {@link DistanceException}.
 */
@Component
public class DistanceMatrixClient {

  private static final ObjectMapper MAPPER = new ObjectMapper();

  private static final String API_URL = "https://maps.googleapis.com/maps/api/distancematrix/json";

  private final RestClient restClient;

  @Value("${google.maps.api.key}")
  private String apiKey;

  public DistanceMatrixClient(@Qualifier("genericRestClient") RestClient restClient) {
    this.restClient = restClient;
  }

  public DistanceResponse getDistance(
      double originLat, double originLng, double destLat, double destLng) {
    String url = buildApiUrl(originLat, originLng, destLat, destLng);
    String response =
        restClient
            .get()
            .uri(url)
            .accept(LegacyAccept.RESPOSTA_STRING)
            .retrieve()
            .body(String.class);
    return parseDistanceResponse(response);
  }

  private String buildApiUrl(double originLat, double originLng, double destLat, double destLng) {
    return UriComponentsBuilder.newInstance()
        .uri(java.net.URI.create(API_URL))
        .queryParam("origins", originLat + "," + originLng)
        .queryParam("destinations", destLat + "," + destLng)
        .queryParam("key", apiKey)
        .build()
        .toUriString();
  }

  private DistanceResponse parseDistanceResponse(String response) {
    try {
      JsonNode element = MAPPER.readTree(response).path("rows").path(0).path("elements").path(0);

      String distance = requireText(element.path("distance").path("text"), "distance.text");
      String duration = requireText(element.path("duration").path("text"), "duration.text");

      return new DistanceResponse(distance, duration);
    } catch (Exception e) {
      throw new DistanceException(
          "Erro ao analisar a resposta da API de distância: " + e.getMessage());
    }
  }

  private static String requireText(JsonNode node, String campo) {
    if (!node.isTextual()) {
      throw new IllegalArgumentException(
          "campo rows[0].elements[0]." + campo + " ausente ou não é texto");
    }
    return node.textValue();
  }
}
