package com.hortifruti.sl.hortifruti.config.email;

import com.hortifruti.sl.hortifruti.config.http.EagerStatusInterceptor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

@Configuration
public class GenericRestClientConfig {

  private static final int CONNECT_TIMEOUT_MS = 30000;
  private static final int READ_TIMEOUT_MS = 30000;

  /**
   * Cliente genérico (OpenWeather, Distance Matrix, UltraMsg).
   *
   * <p>Nome do bean deliberadamente diferente de "restClient"/"restTemplate": há beans RestClient
   * com SSLContext/certificado mTLS (bbRestClient, billetRestClient). Se o {@code @Qualifier} de
   * algum consumidor for perdido (ex.: lombok.config ausente no build), o Spring cai no fallback de
   * autowiring por nome do parâmetro/campo, e um bean com nome genérico bateria por acidente com um
   * campo que deveria receber o bean mTLS. Já aconteceu em produção (ver diagnostico-mtls.md).
   */
  @Bean(name = "genericRestClient")
  public RestClient genericRestClient() {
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
