package com.hortifruti.sl.hortifruti.integration.gemini;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;

/**
 * Transporte HTTP da API {@code generateContent} do Gemini: URL do modelo, autenticação por {@code
 * x-goog-api-key}, cabeçalhos e tradução das falhas HTTP para exceções da integração. Não conhece
 * prompt, schema nem modelo interno — recebe e devolve JSON como {@code String}.
 *
 * <p>Corpo e resposta trafegam como String pura, nunca como JsonNode/ObjectNode: o projeto roda
 * Spring Boot 4, cujo RestTemplate usa por padrão o conversor Jackson 3 (tools.jackson.databind),
 * incompatível com o Jackson 2 clássico usado no resto do backend. Quem serializa/parseia é o
 * chamador, com o ObjectMapper do projeto.
 */
@Component
public class GeminiApiClient {

  private static final String API_URL_TEMPLATE =
      "https://generativelanguage.googleapis.com/v1beta/models/%s:generateContent";

  private final RestTemplate geminiRestTemplate;

  @Value("${gemini.api.key}")
  private String apiKey;

  @Value("${gemini.model}")
  private String model;

  public GeminiApiClient(@Qualifier("geminiRestTemplate") RestTemplate geminiRestTemplate) {
    this.geminiRestTemplate = geminiRestTemplate;
  }

  /** {@code false} quando a chave da API não está configurada (nenhuma chamada será tentada). */
  public boolean isConfigured() {
    return apiKey != null && !apiKey.isBlank();
  }

  /**
   * Envia o corpo já serializado e devolve o corpo bruto da resposta (pode ser {@code null}).
   *
   * @throws GeminiUnavailableException HTTP 503 (sobrecarga normalmente passageira)
   * @throws GeminiCallException qualquer outra falha de transporte/HTTP (inclui timeout)
   */
  public String generateContent(String requestJson) {
    HttpHeaders headers = new HttpHeaders();
    headers.setContentType(MediaType.APPLICATION_JSON);
    headers.set("x-goog-api-key", apiKey);
    HttpEntity<String> entity = new HttpEntity<>(requestJson, headers);
    String url = API_URL_TEMPLATE.formatted(model);
    try {
      return geminiRestTemplate.postForObject(url, entity, String.class);
    } catch (HttpServerErrorException.ServiceUnavailable e) {
      throw new GeminiUnavailableException(e);
    } catch (RestClientException e) {
      throw new GeminiCallException(e);
    }
  }
}
