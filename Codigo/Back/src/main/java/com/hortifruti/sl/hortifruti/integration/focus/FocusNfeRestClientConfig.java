package com.hortifruti.sl.hortifruti.integration.focus;

import com.hortifruti.sl.hortifruti.config.http.EagerStatusInterceptor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

/**
 * Cliente HTTP único para toda a integração com a Focus NFe: {@link FocusNfeApiClient} (emissão,
 * consulta e cancelamento de NF-e) e o download de XML/DANFE em {@code
 * FiscalNoteXmlStorageService}/{@code DanfeXmlService}. Antes, cada um desses pontos usava um
 * cliente e timeout próprios (um cliente compartilhado com domínios não relacionados, WebClient com
 * 60s de timeout, WebClient com 100s de timeout) — qualquer ajuste precisava ser replicado em 3
 * lugares, e já haviam divergido sem motivo.
 *
 * <p>O timeout de leitura usa o maior dos valores anteriores (download de DANFE em PDF, o mais
 * lento dos três), aplicado uniformemente: folga extra numa chamada JSON rápida não tem custo real.
 */
@Configuration
public class FocusNfeRestClientConfig {

  private static final int CONNECT_TIMEOUT_MS = 10_000;
  private static final int READ_TIMEOUT_MS = 100_000;

  /**
   * Cliente usado pelo {@link FocusNfeApiClient}. O {@link EagerStatusInterceptor} mantém {@code
   * ResourceAccessException} em falha de rede de POST/DELETE (o retry de GET/DELETE do cliente
   * depende dela).
   */
  @Bean(name = "focusNfeRestClient")
  public RestClient focusNfeRestClient() {
    return RestClient.builder()
        .requestFactory(requestFactory())
        .requestInterceptor(new EagerStatusInterceptor())
        .build();
  }

  private static SimpleClientHttpRequestFactory requestFactory() {
    SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
    factory.setConnectTimeout(CONNECT_TIMEOUT_MS);
    factory.setReadTimeout(READ_TIMEOUT_MS);
    return factory;
  }
}
