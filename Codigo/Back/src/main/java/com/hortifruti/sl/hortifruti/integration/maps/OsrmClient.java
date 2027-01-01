package com.hortifruti.sl.hortifruti.integration.maps;

import com.hortifruti.sl.hortifruti.config.http.LegacyAccept;
import com.hortifruti.sl.hortifruti.dto.maps.RoutePointResponse;
import com.hortifruti.sl.hortifruti.exception.maps.MapsProviderException;
import com.hortifruti.sl.hortifruti.util.LogSanitizer;
import java.io.IOException;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Cliente de rotas compatível com o OSRM ({@code /route/v1/driving/...}). O servidor vem de {@code
 * osrm.base-url}: trocar o OSRM público por um próprio (ou outro serviço com a mesma API) é só
 * configuração, sem mudar código nem o frontend. A rota é usada apenas para DESENHAR a linha no
 * mapa; o valor do frete não depende dela.
 */
@Slf4j
@Component
public class OsrmClient {

  private static final ObjectMapper MAPPER = new ObjectMapper();

  static final int MAX_POINTS = 50_000;
  static final String DEFAULT_BASE_URL = "https://router.project-osrm.org";
  private static final String UNAVAILABLE = "Não foi possível traçar a rota agora.";

  private final RestClient restClient;
  private final String baseUrl;
  private final String userAgent;

  public OsrmClient(
      @Qualifier("mapsRestClient") RestClient restClient,
      @Value("${osrm.base-url:https://router.project-osrm.org}") String baseUrl,
      @Value("${osrm.user-agent:hortifruti-sl-backend (rota de frete)}") String userAgent) {
    this.restClient = restClient;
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

    try {
      String body =
          restClient
              .get()
              .uri(uri)
              .header(HttpHeaders.USER_AGENT, userAgent)
              .accept(LegacyAccept.RESPOSTA_STRING)
              .retrieve()
              .body(String.class);
      if (body == null || body.isBlank()) {
        // Contrato do OSRM: resposta de sucesso sempre traz JSON com "code". Mantém-se o resultado
        // (sem linha de rota; o frete não depende dela), mas o evento deixa de ser silencioso.
        log.warn("OSRM respondeu sem corpo; a rota será vazia");
      }
      JsonNode root = MAPPER.readTree(body == null ? "{}" : body);
      if (!root.isObject()) {
        throw new IOException("resposta não é um objeto JSON");
      }
      registrarCodigoInesperado(root);
      JsonNode routes = root.path("routes");
      if (!routes.isArray() || routes.isEmpty()) {
        return List.of();
      }
      if (!routes.get(0).isObject()) {
        throw new IOException("rota inválida");
      }
      JsonNode coordinates = routes.get(0).path("geometry").path("coordinates");
      if (!coordinates.isArray() || coordinates.isEmpty() || coordinates.size() > MAX_POINTS) {
        return List.of();
      }
      List<RoutePointResponse> points = new ArrayList<>(coordinates.size());
      for (JsonNode point : coordinates) {
        if (!point.isArray() || point.size() < 2) {
          return List.of();
        }
        double lng = number(point.get(0));
        double lat = number(point.get(1));
        if (Math.abs(lat) > 90 || Math.abs(lng) > 180) {
          return List.of();
        }
        points.add(new RoutePointResponse(lat, lng));
      }
      return points;
    } catch (IOException | RuntimeException e) {
      log.error("Falha ao consultar o serviço de rotas: {}", e.getClass().getSimpleName());
      throw new MapsProviderException(UNAVAILABLE);
    }
  }

  /**
   * Pela documentação do OSRM, erro vem com HTTP 400 e sucesso com HTTP 200 e {@code code=Ok};
   * {@code NoRoute} (sem rota entre os pontos) é um desfecho esperado, não uma falha. Um {@code
   * code} DIFERENTE de {@code Ok}/{@code NoRoute} num HTTP 200 não é esperado: o resultado continua
   * sendo "sem rota" (contrato inalterado), mas vira um aviso. Só o código (truncado e sem
   * caracteres de controle) vai ao log; nunca URL, coordenadas ou o corpo do provedor.
   */
  private static void registrarCodigoInesperado(JsonNode root) {
    JsonNode code = root.get("code");
    if (code == null || code.isNull()) {
      return;
    }
    String valor = code.isTextual() ? code.textValue() : "<não textual>";
    if ("Ok".equals(valor) || "NoRoute".equals(valor)) {
      return;
    }
    String seguro = LogSanitizer.safe(valor);
    log.warn(
        "OSRM respondeu HTTP 200 com code inesperado: {}",
        seguro.length() > 40 ? seguro.substring(0, 40) + "…" : seguro);
  }

  /**
   * Número JSON (ou texto numérico, como o parser anterior aceitava); qualquer outro tipo falha.
   */
  private static double number(JsonNode node) {
    if (node.isNumber()) {
      return node.doubleValue();
    }
    if (node.isTextual()) {
      return Double.parseDouble(node.textValue());
    }
    throw new IllegalArgumentException("coordenada não numérica");
  }
}
