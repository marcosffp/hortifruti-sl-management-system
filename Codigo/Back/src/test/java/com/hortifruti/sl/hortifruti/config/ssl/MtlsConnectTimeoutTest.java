package com.hortifruti.sl.hortifruti.config.ssl;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.concurrent.TimeUnit;
import org.apache.hc.client5.http.config.ConnectionConfig;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * O httpclient5 5.7 usa 3 minutos de connect-timeout quando nada é configurado ({@code
 * ConnectionConfig.DEFAULT}). A fábrica mTLS fixa 30 s, alinhado aos demais prazos dela.
 */
class MtlsConnectTimeoutTest {

  @Test
  @DisplayName("Padrão da biblioteca (referência): connect-timeout de 3 minutos")
  void padraoDaBiblioteca() {
    assertThat(ConnectionConfig.DEFAULT.getConnectTimeout().toMinutes()).isEqualTo(3);
  }

  @Test
  @DisplayName("A fábrica mTLS fixa connect-timeout explícito de 30 s e não altera o resto")
  void fabricaFixaConnectTimeout() {
    ConnectionConfig config = MtlsRestClientFactory.connectionConfig();

    assertThat(config.getConnectTimeout().toSeconds()).isEqualTo(30);
    assertThat(config.getConnectTimeout().getTimeUnit()).isEqualTo(TimeUnit.SECONDS);
    assertThat(config.getSocketTimeout()).isEqualTo(ConnectionConfig.DEFAULT.getSocketTimeout());
    assertThat(config.getTimeToLive()).isEqualTo(ConnectionConfig.DEFAULT.getTimeToLive());
    assertThat(config.getValidateAfterInactivity())
        .isEqualTo(ConnectionConfig.DEFAULT.getValidateAfterInactivity());
  }
}
