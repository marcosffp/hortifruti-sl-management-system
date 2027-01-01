package com.hortifruti.sl.hortifruti.integration.maps;

import com.hortifruti.sl.hortifruti.config.http.LegacyAccept;
import com.hortifruti.sl.hortifruti.dto.maps.PlaceDetailsResponse;
import com.hortifruti.sl.hortifruti.dto.maps.PlacePredictionResponse;
import com.hortifruti.sl.hortifruti.exception.maps.MapsProviderException;
import java.io.IOException;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriComponentsBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Cliente do Google Places (autocomplete e detalhes). Roda só no backend: a chave nunca chega ao
 * navegador nem ao servidor Next. A URL (que contém a chave) jamais é registrada em log; falhas
 * viram {@link MapsProviderException} com mensagem genérica.
 */
@Slf4j
@Component
public class PlacesClient {

  private static final ObjectMapper MAPPER = new ObjectMapper();

  static final String AUTOCOMPLETE_URL =
      "https://maps.googleapis.com/maps/api/place/autocomplete/json";
  static final String DETAILS_URL = "https://maps.googleapis.com/maps/api/place/details/json";
  private static final String UNAVAILABLE = "Não foi possível consultar endereços agora.";

  private final RestClient restClient;
  private final String apiKey;

  /**
   * {@code google.places.api.key} permite usar uma chave própria para o Places (recomendado:
   * restringir por API e separar da chave do Distance Matrix). Sem ela, cai na chave existente.
   */
  public PlacesClient(
      @Qualifier("mapsRestClient") RestClient restClient,
      @Value("${google.places.api.key:}") String placesKey,
      @Value("${google.maps.api.key:}") String mapsKey) {
    this.restClient = restClient;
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

    JsonNode json = fetch(uri);
    String status = text(json, "status", "");
    if ("ZERO_RESULTS".equals(status)) {
      return List.of();
    }
    requireOk(status, json);

    JsonNode predictions = json.path("predictions");
    List<PlacePredictionResponse> result = new ArrayList<>();
    if (!predictions.isArray()) {
      return result;
    }
    for (JsonNode item : predictions) {
      if (!item.isObject()) continue;
      String description = text(item, "description", null);
      String placeId = text(item, "place_id", null);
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

    JsonNode json = fetch(uri);
    requireOk(text(json, "status", ""), json);

    JsonNode result = json.path("result");
    if (!result.isObject()) {
      throw new MapsProviderException(UNAVAILABLE);
    }
    String formatted = text(result, "formatted_address", null);
    JsonNode components = result.path("address_components");
    PlaceDetailsResponse.Coordinates coordinates = null;
    JsonNode location = result.path("geometry").path("location");
    if (location.isObject() && location.hasNonNull("lat") && location.hasNonNull("lng")) {
      coordinates =
          new PlaceDetailsResponse.Coordinates(
              coordinate(location.get("lat")), coordinate(location.get("lng")));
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

  private static String component(JsonNode components, String type, boolean longName) {
    if (!components.isArray()) return null;
    for (JsonNode c : components) {
      JsonNode types = c.path("types");
      if (!types.isArray()) continue;
      for (JsonNode t : types) {
        if (type.equals(t.asText(""))) {
          return text(c, longName ? "long_name" : "short_name", null);
        }
      }
    }
    return null;
  }

  /** Valor escalar do campo como texto; ausente ou {@code null} no JSON devolve {@code padrao}. */
  private static String text(JsonNode node, String field, String padrao) {
    JsonNode value = node.path(field);
    if (value.isMissingNode() || value.isNull()) {
      return padrao;
    }
    return (value.isObject() || value.isArray()) ? value.toString() : value.asText();
  }

  private static double coordinate(JsonNode node) {
    if (node.isNumber()) {
      return node.doubleValue();
    }
    log.error("Google Places devolveu coordenada não numérica");
    throw new MapsProviderException(UNAVAILABLE);
  }

  private JsonNode fetch(URI uri) {
    if (apiKey == null || apiKey.isBlank()) {
      log.error("Chave do Google Places não configurada");
      throw new MapsProviderException(UNAVAILABLE);
    }
    try {
      String body =
          restClient
              .get()
              .uri(uri)
              .accept(LegacyAccept.RESPOSTA_STRING)
              .retrieve()
              .body(String.class);
      JsonNode root = MAPPER.readTree(body == null ? "{}" : body);
      if (!root.isObject()) {
        throw new IOException("resposta não é um objeto JSON");
      }
      return root;
    } catch (IOException | RuntimeException e) {
      // Só o tipo: a mensagem/URL da exceção pode conter a chave.
      log.error("Falha ao consultar o Google Places: {}", e.getClass().getSimpleName());
      throw new MapsProviderException(UNAVAILABLE);
    }
  }

  private static void requireOk(String status, JsonNode json) {
    if (!"OK".equals(status)) {
      // `error_message` do Google pode citar IP/referrer; vai ao log, nunca ao cliente.
      log.error(
          "Google Places respondeu {} ({})",
          status,
          text(json, "error_message", "sem detalhe").replaceAll("(?i)key=\\S+", "key=[redigido]"));
      throw new MapsProviderException(UNAVAILABLE);
    }
  }
}
