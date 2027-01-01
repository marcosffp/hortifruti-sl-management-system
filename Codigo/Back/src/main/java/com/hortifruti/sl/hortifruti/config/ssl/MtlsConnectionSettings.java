package com.hortifruti.sl.hortifruti.config.ssl;

import java.util.List;
import java.util.function.BiFunction;
import java.util.function.Supplier;
import lombok.Builder;
import org.apache.hc.client5.http.HttpRequestRetryStrategy;
import org.apache.hc.core5.http.Header;
import org.apache.hc.core5.util.Timeout;

/**
 * Parâmetros que variam entre os clientes mTLS (BB, Sicoob/Billet), consumidos por {@link
 * MtlsRestClientFactory} para montar o {@link org.springframework.web.client.RestClient}.
 */
@Builder
public class MtlsConnectionSettings {

  private final int maxConnTotal;
  private final int maxConnPerRoute;
  private final Timeout connectionKeepAlive;

  @Builder.Default private final List<Header> defaultHeaders = List.of();

  /** URL opcional de proxy HTTP (ex.: http://user:senha@host:porta) para IP de saída fixo. */
  private final String proxyUrl;

  /**
   * Política de retry do Apache; {@code null} mantém a padrão da biblioteca (comportamento
   * histórico de BB e Sicoob).
   */
  private final HttpRequestRetryStrategy retryStrategy;

  private final Supplier<RuntimeException> missingCertificateException;
  private final BiFunction<String, Throwable, RuntimeException> exceptionWrapper;

  public int getMaxConnTotal() {
    return maxConnTotal;
  }

  public int getMaxConnPerRoute() {
    return maxConnPerRoute;
  }

  public Timeout getConnectionKeepAlive() {
    return connectionKeepAlive;
  }

  public List<Header> getDefaultHeaders() {
    return defaultHeaders;
  }

  public HttpRequestRetryStrategy getRetryStrategy() {
    return retryStrategy;
  }

  public String getProxyUrl() {
    return proxyUrl;
  }

  public RuntimeException missingCertificateException() {
    return missingCertificateException.get();
  }

  public RuntimeException wrapException(String message, Throwable cause) {
    return exceptionWrapper.apply(message, cause);
  }
}
