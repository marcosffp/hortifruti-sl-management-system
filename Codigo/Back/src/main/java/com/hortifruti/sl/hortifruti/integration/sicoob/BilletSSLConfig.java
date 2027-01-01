package com.hortifruti.sl.hortifruti.integration.sicoob;

import com.hortifruti.sl.hortifruti.config.ssl.MtlsConnectionSettings;
import com.hortifruti.sl.hortifruti.config.ssl.MtlsRestClientFactory;
import com.hortifruti.sl.hortifruti.config.ssl.NoPostStatusRetryStrategy;
import com.hortifruti.sl.hortifruti.exception.billet.BilletException;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.hc.client5.http.HttpRequestRetryStrategy;
import org.apache.hc.core5.http.message.BasicHeader;
import org.apache.hc.core5.util.Timeout;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;

@Slf4j
@Configuration
@RequiredArgsConstructor
public class BilletSSLConfig {

  private final MtlsRestClientFactory mtlsRestClientFactory;

  /** Proxy com IP fixo (opcional): http://usuario:senha@host:porta. Vazio = conexão direta. */
  @Value("${sicoob.proxy.url:}")
  private String proxyUrl;

  /**
   * Cliente mTLS do Sicoob usado por {@code SicoobToken} (POST do token OAuth) e {@code
   * SicoobExtratoClient} (GET): política de retry PADRÃO do Apache, como sempre foi.
   */
  @Bean(name = "billetRestClient")
  public RestClient billetRestClient() {
    return mtlsRestClientFactory.create(settings(null));
  }

  /**
   * Cliente mTLS exclusivo do {@code BilletHttpClient} (emissão, baixa e consulta de boleto). Mesma
   * conta, certificado, proxy, headers, prazos e limites de pool do {@code billetRestClient}; a
   * única diferença é a política de retry: uma resposta 429/503 a um POST (emissão ou baixa) NÃO é
   * repetida pelo Apache, porque a operação pode já ter sido processada e a idempotência não está
   * comprovada (ver {@link NoPostStatusRetryStrategy}). GET e erros de I/O seguem como antes.
   *
   * <p>Fica em bean próprio porque o Apache só aceita a estratégia de retry por cliente, e o token
   * e o extrato do Sicoob (que continuam repetindo) usam o bean acima. Consequência: pool próprio
   * (mesmos 20 total / 10 por rota).
   */
  @Bean(name = "billetBoletoRestClient")
  public RestClient billetBoletoRestClient() {
    return mtlsRestClientFactory.create(settings(new NoPostStatusRetryStrategy()));
  }

  private MtlsConnectionSettings settings(HttpRequestRetryStrategy retryStrategy) {
    return MtlsConnectionSettings.builder()
        .maxConnTotal(20)
        .maxConnPerRoute(10)
        .connectionKeepAlive(Timeout.ofMinutes(2))
        .proxyUrl(proxyUrl)
        .defaultHeaders(
            List.of(
                new BasicHeader("Accept", "application/json"),
                new BasicHeader("Content-Type", "application/json"),
                new BasicHeader("User-Agent", "Hortifruti-SL/1.0")))
        .missingCertificateException(
            () -> new BilletException("Arquivo PFX não encontrado no caminho especificado"))
        .exceptionWrapper(
            (message, cause) ->
                new BilletException("Erro ao configurar SSL para o Sicoob: " + message, cause))
        .retryStrategy(retryStrategy)
        .build();
  }
}
