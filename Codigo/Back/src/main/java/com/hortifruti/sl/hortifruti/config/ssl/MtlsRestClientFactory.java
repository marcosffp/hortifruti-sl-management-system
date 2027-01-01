package com.hortifruti.sl.hortifruti.config.ssl;

import static java.nio.charset.StandardCharsets.UTF_8;

import com.hortifruti.sl.hortifruti.config.Base64FileDecoder;
import java.io.File;
import java.io.FileInputStream;
import java.net.URI;
import java.net.URLDecoder;
import java.security.KeyStore;
import javax.net.ssl.KeyManager;
import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.hc.client5.http.auth.AuthScope;
import org.apache.hc.client5.http.auth.UsernamePasswordCredentials;
import org.apache.hc.client5.http.config.ConnectionConfig;
import org.apache.hc.client5.http.config.RequestConfig;
import org.apache.hc.client5.http.config.RequestConfig.Builder;
import org.apache.hc.client5.http.config.TlsConfig;
import org.apache.hc.client5.http.impl.auth.BasicCredentialsProvider;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.client5.http.impl.classic.HttpClientBuilder;
import org.apache.hc.client5.http.impl.classic.HttpClients;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManager;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManagerBuilder;
import org.apache.hc.client5.http.ssl.ClientTlsStrategyBuilder;
import org.apache.hc.client5.http.ssl.TlsSocketStrategy;
import org.apache.hc.core5.http.HttpHost;
import org.apache.hc.core5.http.ssl.TLS;
import org.apache.hc.core5.util.Timeout;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.HttpComponentsClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/**
 * Base compartilhada para os clientes HTTP mTLS do BB e do Sicoob/Billet: ambos reaproveitam o
 * mesmo certificado e-CNPJ (env vars DOCUMENT_PFX/PASSWORD_PFX, propriedades {@code
 * mtls.shared-certificate.*}, ver {@link Base64FileDecoder}), a mesma config TLS 1.2/1.3 e o mesmo
 * padrão de timeout — só o pool de conexões, os headers padrão e o tipo de exceção lançada variam
 * por integração. O namespace {@code mtls.shared-certificate} é deliberado: torna explícito que
 * rotacionar esse certificado para uma integração (ex.: BB) afeta a outra (Sicoob/Billet) também.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class MtlsRestClientFactory {

  /**
   * Prazo do connect TCP (inclusive até o proxy, quando há). Sem ele, o httpclient5 5.7 usa o
   * padrão de 3 minutos ({@code ConnectionConfig.DEFAULT}), bem acima dos 30 s dos demais prazos
   * desta fábrica: um destino que não responde ao SYN prenderia a thread por 3 minutos.
   */
  static final Timeout CONNECT_TIMEOUT = Timeout.ofSeconds(30);

  private final Base64FileDecoder base64FileDecoder;

  @Value("${mtls.shared-certificate.pfx-password}")
  private String pfxPassword;

  public RestClient create(MtlsConnectionSettings settings) {
    try {
      base64FileDecoder.decodePfx();
      File pfxFile = base64FileDecoder.getPfxFile();
      if (pfxFile == null || !pfxFile.isFile()) {
        throw settings.missingCertificateException();
      }

      KeyStore keyStore = KeyStore.getInstance("PKCS12");
      try (FileInputStream instream = new FileInputStream(pfxFile)) {
        keyStore.load(instream, pfxPassword.toCharArray());
      }

      KeyManagerFactory keyManagerFactory =
          KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
      keyManagerFactory.init(keyStore, pfxPassword.toCharArray());

      KeyManager[] keyManagers = keyManagerFactory.getKeyManagers();

      SSLContext sslContext = SSLContext.getInstance("TLS");
      sslContext.init(keyManagers, null, null);

      TlsSocketStrategy tlsSocketStrategy =
          ClientTlsStrategyBuilder.create()
              .setSslContext(sslContext)
              .setTlsVersions(TLS.V_1_2, TLS.V_1_3)
              .buildClassic();

      TlsConfig tlsConfig = TlsConfig.custom().setHandshakeTimeout(Timeout.ofSeconds(30)).build();

      PoolingHttpClientConnectionManager connectionManager =
          PoolingHttpClientConnectionManagerBuilder.create()
              .setTlsSocketStrategy(tlsSocketStrategy)
              .setDefaultTlsConfig(tlsConfig)
              .setDefaultConnectionConfig(connectionConfig())
              .setMaxConnTotal(settings.getMaxConnTotal())
              .setMaxConnPerRoute(settings.getMaxConnPerRoute())
              .build();

      Builder requestConfigBuilder =
          RequestConfig.custom()
              .setConnectionRequestTimeout(Timeout.ofSeconds(30))
              .setResponseTimeout(Timeout.ofSeconds(30));
      if (settings.getConnectionKeepAlive() != null) {
        requestConfigBuilder.setConnectionKeepAlive(settings.getConnectionKeepAlive());
      }

      HttpClientBuilder clientBuilder =
          HttpClients.custom()
              .setConnectionManager(connectionManager)
              .setDefaultHeaders(settings.getDefaultHeaders())
              .setDefaultRequestConfig(requestConfigBuilder.build());

      if (settings.getRetryStrategy() != null) {
        clientBuilder.setRetryStrategy(settings.getRetryStrategy());
      }

      applyProxy(clientBuilder, settings.getProxyUrl());

      CloseableHttpClient httpClient = clientBuilder.build();

      HttpComponentsClientHttpRequestFactory factory = new HttpComponentsClientHttpRequestFactory();
      factory.setHttpClient(httpClient);

      return RestClient.builder().requestFactory(factory).build();

    } catch (RuntimeException e) {
      throw e;
    } catch (Exception e) {
      // O detalhe original (caminho de arquivo, mensagem de biblioteca TLS) fica só no log do
      // servidor — embuti-lo na mensagem da exceção de negócio a exporia crua ao cliente da API
      // via GlobalExceptionHandler, que devolve ex.getMessage() diretamente.
      log.error("Falha ao configurar conexão mTLS: {}", e.getMessage(), e);
      throw settings.wrapException(
          "Falha ao configurar a conexão segura (mTLS). Consulte os logs do servidor para detalhes.",
          e);
    }
  }

  static ConnectionConfig connectionConfig() {
    return ConnectionConfig.custom().setConnectTimeout(CONNECT_TIMEOUT).build();
  }

  /**
   * Roteia o tráfego por um proxy HTTP (túnel CONNECT, então o mTLS segue ponta a ponta). Usado
   * para sair por um IP fixo, exigido pela lista de IPs autorizados do Sicoob. Sem URL, não faz
   * nada.
   */
  private void applyProxy(HttpClientBuilder clientBuilder, String proxyUrl) {
    if (proxyUrl == null || proxyUrl.isBlank()) {
      return;
    }
    URI uri = URI.create(proxyUrl.trim());
    if (uri.getHost() == null) {
      throw new IllegalArgumentException(
          "URL de proxy inválida (esperado http://usuario:senha@host:porta).");
    }
    int port = uri.getPort() > 0 ? uri.getPort() : 80;
    String scheme = uri.getScheme() == null ? "http" : uri.getScheme();
    HttpHost proxy = new HttpHost(scheme, uri.getHost(), port);
    clientBuilder.setProxy(proxy);

    String userInfo = uri.getRawUserInfo();
    if (userInfo != null && !userInfo.isEmpty()) {
      int sep = userInfo.indexOf(':');
      String user = URLDecoder.decode(sep < 0 ? userInfo : userInfo.substring(0, sep), UTF_8);
      String pass = sep < 0 ? "" : URLDecoder.decode(userInfo.substring(sep + 1), UTF_8);
      BasicCredentialsProvider credentials = new BasicCredentialsProvider();
      credentials.setCredentials(
          new AuthScope(proxy), new UsernamePasswordCredentials(user, pass.toCharArray()));
      clientBuilder.setDefaultCredentialsProvider(credentials);
    }
    log.info("[mTLS] Tráfego roteado via proxy {}:{}", uri.getHost(), port);
  }
}
