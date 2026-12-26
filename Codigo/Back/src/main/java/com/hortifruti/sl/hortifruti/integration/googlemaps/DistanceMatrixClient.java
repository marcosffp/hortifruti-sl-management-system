package com.hortifruti.sl.hortifruti.integration.googlemaps;

import com.hortifruti.sl.hortifruti.dto.freight.DistanceResponse;
import com.hortifruti.sl.hortifruti.exception.freight.DistanceException;
import org.json.JSONObject;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.util.UriComponentsBuilder;

/**
 * Cliente da Distance Matrix API do Google Maps: monta a URL (origem/destino/chave), faz o GET e
 * converte a resposta no resultado interno ({@link DistanceResponse}, texto de distância e
 * duração). Falhas de transporte propagam como as exceções do {@link RestTemplate}; resposta fora
 * do formato esperado vira {@link DistanceException}.
 */
@Component
public class DistanceMatrixClient {

  private static final String API_URL = "https://maps.googleapis.com/maps/api/distancematrix/json";

  private final RestTemplate restTemplate;

  @Value("${google.maps.api.key}")
  private String apiKey;

  public DistanceMatrixClient(@Qualifier("genericRestTemplate") RestTemplate restTemplate) {
    this.restTemplate = restTemplate;
  }

  public DistanceResponse getDistance(
      double originLat, double originLng, double destLat, double destLng) {
    String url = buildApiUrl(originLat, originLng, destLat, destLng);
    String response = restTemplate.getForObject(url, String.class);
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
      JSONObject jsonResponse = new JSONObject(response);
      JSONObject row = jsonResponse.getJSONArray("rows").getJSONObject(0);
      JSONObject element = row.getJSONArray("elements").getJSONObject(0);

      String distance = element.getJSONObject("distance").getString("text");
      String duration = element.getJSONObject("duration").getString("text");

      return new DistanceResponse(distance, duration);
    } catch (Exception e) {
      throw new DistanceException(
          "Erro ao analisar a resposta da API de distância: " + e.getMessage());
    }
  }
}
