package com.hortifruti.sl.hortifruti.integration.maps;

import com.hortifruti.sl.hortifruti.dto.maps.RoutePointResponse;
import com.hortifruti.sl.hortifruti.exception.maps.MapsProviderException;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import lombok.extern.slf4j.Slf4j;
import org.json.JSONArray;
import org.json.JSONObject;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestTemplate;

/**
 * Cliente de rotas compatível com o OSRM ({@code /route/v1/driving/...}). O servidor vem de {@code
 * osrm.base-url}: trocar o OSRM público por um próprio (ou outro serviço com a mesma API) é só
 * configuração, sem mudar código nem o frontend. A rota é usada apenas para DESENHAR a linha no
 * mapa; o valor do frete não depende dela.
 */
@Slf4j
@Component
public class OsrmClient {

  static final int MAX_POINTS = 50_000;
  static final String DEFAULT_BASE_URL = "https://router.project-osrm.org";
  private static final String UNAVAILABLE = "Não foi possível traçar a rota agora.";

  private final RestTemplate restTemplate;
  private final String baseUrl;
  private final String userAgent;

  public OsrmClient(
      @Qualifier("mapsRestTemplate") RestTemplate restTemplate,
      @Value("${osrm.base-url:https://router.project-osrm.org}") String baseUrl,
      @Value("${osrm.user-agent:hortifruti-sl-backend (rota de frete)}") String userAgent) {
    this.restTemplate = restTemplate;
    // Variável de ambiente presente porém vazia (OSRM_BASE_URL=) chega aqui como "": usa o padrão.
    String url = (baseUrl == null || baseUrl.isBlank()) ? DEFAULT_BASE_URL : baseUrl.strip();
    this.baseUrl = url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
    this.userAgent = userAgent;
  }

  public List<RoutePointResponse> route(
      double originLat, double originLng, double destLat, double destLng) {
    // Locale.ROOT: ponto decimal sempre, nunca vírgula, independentemente do locale do servidor.
    URI uri =
        URI.create(
            String.format(
                Locale.ROOT,
                "%s/route/v1/driving/%.6f,%.6f;%.6f,%.6f?overview=full&geometries=geojson",
                baseUrl,
                originLng,
                originLat,
                destLng,
                destLat));
    HttpHeaders headers = new HttpHeaders();
    headers.set(HttpHeaders.USER_AGENT, userAgent);

    try {
      String body =
          restTemplate
              .exchange(uri, HttpMethod.GET, new HttpEntity<>(headers), String.class)
              .getBody();
      JSONArray routes = new JSONObject(body == null ? "{}" : body).optJSONArray("routes");
      if (routes == null || routes.length() == 0) {
        return List.of();
      }
      JSONObject geometry = routes.getJSONObject(0).optJSONObject("geometry");
      JSONArray coordinates = geometry == null ? null : geometry.optJSONArray("coordinates");
      if (coordinates == null || coordinates.length() == 0 || coordinates.length() > MAX_POINTS) {
        return List.of();
      }
      List<RoutePointResponse> points = new ArrayList<>(coordinates.length());
      for (int i = 0; i < coordinates.length(); i++) {
        JSONArray point = coordinates.optJSONArray(i);
        if (point == null || point.length() < 2) {
          return List.of();
        }
        double lng = point.getDouble(0);
        double lat = point.getDouble(1);
        if (Math.abs(lat) > 90 || Math.abs(lng) > 180) {
          return List.of();
        }
        points.add(new RoutePointResponse(lat, lng));
      }
      return points;
    } catch (Exception e) {
      // Exception (e não RestClientException | JSONException): no classpath de teste o `org.json` é
      // sombreado pelo android-json, cuja JSONException é checked; a mesma escolha do
      // DistanceMatrixClient.
      log.error("Falha ao consultar o serviço de rotas: {}", e.getClass().getSimpleName());
      throw new MapsProviderException(UNAVAILABLE);
    }
  }
}
