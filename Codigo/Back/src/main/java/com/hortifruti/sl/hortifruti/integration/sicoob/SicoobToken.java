package com.hortifruti.sl.hortifruti.integration.sicoob;

import com.hortifruti.sl.hortifruti.exception.billet.BilletException;
import java.io.IOException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@Slf4j
@Component
@RequiredArgsConstructor
public class SicoobToken {
  private String accessToken;
  private long tokenExpiresAt;

  @Value("${sicoob.client.id}")
  private String clientId;

  @Value("${sicoob.auth.url}")
  private String authUrl;

  @Value("${sicoob.scope}")
  private String scope;

  @Qualifier("billetRestClient")
  private final RestClient restClient;

  @org.springframework.beans.factory.annotation.Qualifier("integrationObjectMapper")
  private final ObjectMapper objectMapper;

  private final EgressIpLogger egressIpLogger;

  public synchronized String getAccessToken() {
    long startedAt = System.currentTimeMillis();
    try {
      if (accessToken != null && System.currentTimeMillis() < tokenExpiresAt - 30000) {
        return accessToken;
      }

      HttpHeaders headers = new HttpHeaders();
      headers.setContentType(MediaType.APPLICATION_FORM_URLENCODED);

      headers.add("Accept", MediaType.APPLICATION_JSON_VALUE);

      MultiValueMap<String, String> body = new LinkedMultiValueMap<>();
      body.add("grant_type", "client_credentials");
      body.add("client_id", clientId);
      body.add("scope", scope);

      startedAt = System.currentTimeMillis();
      ResponseEntity<String> response =
          restClient
              .post()
              .uri(authUrl)
              .headers(h -> h.addAll(headers))
              .body(body)
              .retrieve()
              .toEntity(String.class);

      processTokenResponse(response);

      return accessToken;

    } catch (BilletException ex) {
      // já traz mensagem específica (ex.: resposta vazia, token ausente); não mascarar.
      throw ex;
    } catch (HttpClientErrorException | HttpServerErrorException ex) {
      long elapsedMs = System.currentTimeMillis() - startedAt;
      String detalhe = extractErrorDetail(ex);
      log.error(
          "[Sicoob][token] falha HTTP {} elapsedMs={} authUrl={} ipSaida={} detalhe={}",
          ex.getStatusCode(),
          elapsedMs,
          authUrl,
          egressIpLogger.currentEgressIp(),
          detalhe);
      throw new BilletException(
          "Erro ao obter token de acesso ao Sicoob (HTTP "
              + ex.getStatusCode().value()
              + "). "
              + detalhe,
          ex);
    } catch (ResourceAccessException ex) {
      long elapsedMs = System.currentTimeMillis() - startedAt;
      Throwable rootCause = ex.getCause();
      String causeClass =
          rootCause != null ? rootCause.getClass().getSimpleName() : ex.getClass().getSimpleName();
      String causeMessage = rootCause != null ? rootCause.getMessage() : ex.getMessage();
      log.error(
          "[Sicoob][token] falha de rede/TLS - causaRaiz={} mensagem={} elapsedMs={}",
          causeClass,
          causeMessage,
          elapsedMs);
      throw new BilletException(
          "Erro de rede/TLS ao obter token de acesso ao Sicoob (" + causeClass + ").", ex);
    } catch (Exception ex) {
      log.error("[Sicoob][token] erro inesperado ao obter token", ex);
      throw new BilletException(
          "Erro inesperado ao obter token de acesso ao Sicoob: " + ex.getClass().getSimpleName(),
          ex);
    }
  }

  /** Extrai error/error_description (OAuth2) ou o corpo bruto da resposta de erro do Sicoob. */
  private String extractErrorDetail(HttpStatusCodeException ex) {
    String body = ex.getResponseBodyAsString();
    if (body == null || body.isBlank()) {
      return "Detalhe: resposta sem corpo.";
    }
    try {
      JsonNode node = objectMapper.readTree(body);
      String error = node.path("error").asText("");
      String description = node.path("error_description").asText("");
      if (!error.isBlank() || !description.isBlank()) {
        return "Detalhe: " + (error + " " + description).trim();
      }
      String mensagem = node.path("mensagem").asText("");
      if (!mensagem.isBlank()) {
        return "Detalhe: " + mensagem;
      }
    } catch (Exception parseError) {
      // corpo não é JSON; cai no fallback
    }
    return "Detalhe: " + (body.length() > 300 ? body.substring(0, 300) : body);
  }

  public synchronized void invalidateToken() {
    this.accessToken = null;
    this.tokenExpiresAt = 0;
  }

  private void processTokenResponse(ResponseEntity<String> response) throws IOException {
    if (response.getBody() == null || response.getBody().trim().isEmpty()) {
      throw new BilletException("Resposta de token vazia do servidor.");
    }

    JsonNode jsonResponse = objectMapper.readTree(response.getBody());

    if (!jsonResponse.has("access_token") || jsonResponse.get("access_token").isNull()) {
      throw new BilletException("Token de acesso não encontrado na resposta.");
    }

    this.accessToken = jsonResponse.get("access_token").asText();

    // Usa o expires_in retornado pela API; se ausente, assume 55 minutos como fallback
    long expiresInSeconds =
        jsonResponse.has("expires_in") ? jsonResponse.get("expires_in").asLong(3300) : 3300;
    this.tokenExpiresAt = System.currentTimeMillis() + (expiresInSeconds * 1000);
  }
}
