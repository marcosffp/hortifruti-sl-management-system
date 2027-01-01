package com.hortifruti.sl.hortifruti.integration.sicoob;

import com.hortifruti.sl.hortifruti.config.http.EagerStatusInterceptor;
import com.hortifruti.sl.hortifruti.config.http.LegacyAccept;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * Consulta um serviço de echo externo para descobrir com qual IP de saída a aplicação está saindo
 * para a internet no momento. Usado para diagnosticar se o Sicoob está bloqueando parte das
 * conexões por allowlist de IP (Railway pode variar o IP de saída entre tentativas).
 *
 * <p>Usa um cliente comum, sem o mTLS do Sicoob — o objetivo aqui é só descobrir o IP de saída, não
 * falar com o Sicoob. A consulta roda no listener de {@code ApplicationReadyEvent} e é só
 * diagnóstico: por isso os prazos são curtos e explícitos (sem eles, um serviço de echo que não
 * responde seguraria a thread do listener indefinidamente).
 */
@Slf4j
@Component
public class EgressIpLogger {

  private static final String IP_ECHO_URL = "https://api.ipify.org?format=text";

  static final int CONNECT_TIMEOUT_MS = 3_000;
  static final int READ_TIMEOUT_MS = 5_000;

  private final RestClient restClient;
  private final String ipEchoUrl;

  public EgressIpLogger() {
    this(IP_ECHO_URL, CONNECT_TIMEOUT_MS, READ_TIMEOUT_MS);
  }

  /** Para testes: aponta para um servidor local e permite prazos ainda menores. */
  EgressIpLogger(String ipEchoUrl, int connectTimeoutMs, int readTimeoutMs) {
    this.ipEchoUrl = ipEchoUrl;
    this.restClient =
        RestClient.builder()
            .requestFactory(criarFabrica(connectTimeoutMs, readTimeoutMs))
            .requestInterceptor(new EagerStatusInterceptor())
            .build();
  }

  static SimpleClientHttpRequestFactory criarFabrica(int connectTimeoutMs, int readTimeoutMs) {
    SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
    factory.setConnectTimeout(connectTimeoutMs);
    factory.setReadTimeout(readTimeoutMs);
    return factory;
  }

  /** Loga o IP de saída ao iniciar, para saber qual IP cadastrar na allowlist do Sicoob. */
  @EventListener(ApplicationReadyEvent.class)
  public void logOnStartup() {
    log.info("[EgressIpLogger] IP de saida atual: {}", currentEgressIp());
  }

  /** Retorna o IP de saída atual, ou "desconhecido" se o serviço de echo falhar. */
  public String currentEgressIp() {
    try {
      String ip =
          restClient
              .get()
              .uri(ipEchoUrl)
              .accept(LegacyAccept.RESPOSTA_STRING)
              .retrieve()
              .body(String.class);
      return ip != null ? ip.trim() : "desconhecido";
    } catch (RestClientException ex) {
      log.warn(
          "[EgressIpLogger] falha ao consultar IP de saida via {}: {}", ipEchoUrl, ex.getMessage());
      return "desconhecido";
    }
  }
}
