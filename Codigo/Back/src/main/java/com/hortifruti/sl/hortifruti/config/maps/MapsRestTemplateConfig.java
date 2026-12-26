package com.hortifruti.sl.hortifruti.config.maps;

import java.io.IOException;
import java.net.HttpURLConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestTemplate;

/**
 * RestTemplate das consultas de mapas (Google Places e OSRM). Difere do {@code genericRestTemplate}
 * em dois pontos de segurança: prazo curto (uma consulta de autocomplete que demora mais que isso
 * não serve ao usuário e prende uma thread) e <b>nenhum redirecionamento é seguido</b> (o host vem
 * de configuração; um redirecionamento do fornecedor não pode levar o servidor a outro destino).
 */
@Configuration
public class MapsRestTemplateConfig {

  static final int CONNECT_TIMEOUT_MS = 3_000;
  static final int READ_TIMEOUT_MS = 8_000;

  @Bean(name = "mapsRestTemplate")
  public RestTemplate mapsRestTemplate() {
    SimpleClientHttpRequestFactory factory =
        new SimpleClientHttpRequestFactory() {
          @Override
          protected void prepareConnection(HttpURLConnection connection, String httpMethod)
              throws IOException {
            super.prepareConnection(connection, httpMethod);
            connection.setInstanceFollowRedirects(false);
          }
        };
    factory.setConnectTimeout(CONNECT_TIMEOUT_MS);
    factory.setReadTimeout(READ_TIMEOUT_MS);
    return new RestTemplate(factory);
  }
}
