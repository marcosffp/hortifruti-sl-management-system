package com.hortifruti.sl.hortifruti.integration.gemini;

import com.hortifruti.sl.hortifruti.config.http.EagerStatusInterceptor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

/**
 * Bean próprio (em vez do {@code genericRestClient} compartilhado) porque a extração de nota
 * precisa de um timeout configurável via {@code gemini.timeout.ms} — a chamada envia uma imagem e
 * pode legitimamente demorar mais que as integrações que só trocam JSON pequeno.
 */
@Configuration
public class GeminiRestClientConfig {

  /** Cliente do {@link GeminiApiClient}, com o prazo vindo de {@code gemini.timeout.ms}. */
  @Bean(name = "geminiRestClient")
  public RestClient geminiRestClient(@Value("${gemini.timeout.ms}") int timeoutMs) {
    return RestClient.builder()
        .requestFactory(requestFactory(timeoutMs))
        .requestInterceptor(new EagerStatusInterceptor())
        .build();
  }

  private static SimpleClientHttpRequestFactory requestFactory(int timeoutMs) {
    SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
    factory.setConnectTimeout(timeoutMs);
    factory.setReadTimeout(timeoutMs);
    return factory;
  }
}
