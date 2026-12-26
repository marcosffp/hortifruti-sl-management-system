package com.hortifruti.sl.hortifruti.integration.maps;

import com.hortifruti.sl.hortifruti.dto.maps.PlaceDetailsResponse;
import com.hortifruti.sl.hortifruti.dto.maps.PlacePredictionResponse;
import com.hortifruti.sl.hortifruti.exception.maps.MapsProviderException;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import lombok.extern.slf4j.Slf4j;
import org.json.JSONArray;
import org.json.JSONObject;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.util.UriComponentsBuilder;

/**
 * Cliente do Google Places (autocomplete e detalhes). Roda só no backend: a chave nunca chega ao
 * navegador nem ao servidor Next. A URL (que contém a chave) jamais é registrada em log; falhas
 * viram {@link MapsProviderException} com mensagem genérica.
 */
@Slf4j
@Component
public class PlacesClient {

  static final String AUTOCOMPLETE_URL =
      "https://maps.googleapis.com/maps/api/place/autocomplete/json";
  static final String DETAILS_URL = "https://maps.googleapis.com/maps/api/place/details/json";
  private static final String UNAVAILABLE = "Não foi possível consultar endereços agora.";

  private final RestTemplate restTemplate;
  private final String apiKey;

  /**
   * {@code google.places.api.key} permite usar uma chave própria para o Places (recomendado:
   * restringir por API e separar da chave do Distance Matrix). Sem ela, cai na chave existente.
   */
  public PlacesClient(
      @Qualifier("mapsRestTemplate") RestTemplate restTemplate,
      @Value("${google.places.api.key:}") String placesKey,
      @Value("${google.maps.api.key:}") String mapsKey) {
    this.restTemplate = restTemplate;
    this.apiKey = (placesKey == null || placesKey.isBlank()) ? mapsKey : placesKey;
  }

  public List<PlacePredictionResponse> autocomplete(String input) {
    URI uri =
        UriComponentsBuilder.fromUriString(AUTOCOMPLETE_URL)
            .queryParam("input", "{input}")
            .queryParam("language", "pt-BR")
            .queryParam("key", "{key}")
            .encode()
            .buildAndExpand(Map.of("input", input, "key", apiKey))
            .toUri();

    JSONObject json = fetch(uri);
    String status = json.optString("status");
    if ("ZERO_RESULTS".equals(status)) {
      return List.of();
    }
    requireOk(status, json);

    JSONArray predictions = json.optJSONArray("predictions");
    List<PlacePredictionResponse> result = new ArrayList<>();
    if (predictions == null) {
      return result;
    }
    for (int i = 0; i < predictions.length(); i++) {
      JSONObject item = predictions.optJSONObject(i);
      if (item == null) continue;
      String description = item.optString("description", null);
      String placeId = item.optString("place_id", null);
      if (description != null && placeId != null) {
        result.add(new PlacePredictionResponse(description, placeId));
      }
    }
    return result;
  }

  public PlaceDetailsResponse details(String placeId) {
    URI uri =
        UriComponentsBuilder.fromUriString(DETAILS_URL)
            .queryParam("place_id", "{placeId}")
            .queryParam("fields", "address_components,geometry,formatted_address")
            .queryParam("key", "{key}")
            .encode()
            .buildAndExpand(Map.of("placeId", placeId, "key", apiKey))
            .toUri();

    JSONObject json = fetch(uri);
    requireOk(json.optString("status"), json);

    JSONObject result = json.optJSONObject("result");
    if (result == null) {
      throw new MapsProviderException(UNAVAILABLE);
    }
    String formatted = result.optString("formatted_address", null);
    JSONArray components = result.optJSONArray("address_components");
    PlaceDetailsResponse.Coordinates coordinates = null;
    JSONObject location =
        result.optJSONObject("geometry") == null
            ? null
            : result.optJSONObject("geometry").optJSONObject("location");
    if (location != null && location.has("lat") && location.has("lng")) {
      coordinates =
          new PlaceDetailsResponse.Coordinates(
              location.getDouble("lat"), location.getDouble("lng"));
    }
    return new PlaceDetailsResponse(
        formatted,
        placeId,
        component(components, "route", true),
        component(components, "sublocality_level_1", true),
        component(components, "administrative_area_level_2", true),
        component(components, "administrative_area_level_1", false),
        coordinates,
        formatted == null
            ? null
            : UriComponentsBuilder.fromUriString("https://www.google.com/maps/search/")
                .queryParam("api", "1")
                .queryParam("query", "{q}")
                .encode()
                .buildAndExpand(Map.of("q", formatted))
                .toUriString());
  }

  private static String component(JSONArray components, String type, boolean longName) {
    if (components == null) return null;
    for (int i = 0; i < components.length(); i++) {
      JSONObject c = components.optJSONObject(i);
      JSONArray types = c == null ? null : c.optJSONArray("types");
      if (types == null) continue;
      for (int t = 0; t < types.length(); t++) {
        if (type.equals(types.optString(t))) {
          return c.optString(longName ? "long_name" : "short_name", null);
        }
      }
    }
    return null;
  }

  private JSONObject fetch(URI uri) {
    if (apiKey == null || apiKey.isBlank()) {
      log.error("Chave do Google Places não configurada");
      throw new MapsProviderException(UNAVAILABLE);
    }
    try {
      String body = restTemplate.getForObject(uri, String.class);
      return new JSONObject(body == null ? "{}" : body);
    } catch (Exception e) {
      // Exception (e não RestClientException | JSONException): no classpath de teste o `org.json` é
      // sombreado pelo android-json, cuja JSONException é checked; a mesma escolha do
      // DistanceMatrixClient.
      // Só o tipo: a mensagem/URL da exceção pode conter a chave.
      log.error("Falha ao consultar o Google Places: {}", e.getClass().getSimpleName());
      throw new MapsProviderException(UNAVAILABLE);
    }
  }

  private static void requireOk(String status, JSONObject json) {
    if (!"OK".equals(status)) {
      // `error_message` do Google pode citar IP/referrer; vai ao log, nunca ao cliente.
      log.error(
          "Google Places respondeu {} ({})",
          status,
          json.optString("error_message", "sem detalhe")
              .replaceAll("(?i)key=\\S+", "key=[redigido]"));
      throw new MapsProviderException(UNAVAILABLE);
    }
  }
}
