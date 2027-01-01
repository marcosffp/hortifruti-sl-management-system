package com.hortifruti.sl.hortifruti.integration.maps;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.hortifruti.sl.hortifruti.exception.maps.MapsProviderException;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

/**
 * Observabilidade do OSRM: o RESULTADO dos casos de borda não muda (lista vazia = "sem linha de
 * rota"; o frete não depende dela), mas um {@code code} inesperado num HTTP 200 e uma resposta sem
 * corpo deixam de ser silenciosos. {@code NoRoute} é desfecho esperado e não gera aviso. O log
 * nunca contém URL, coordenadas nem o corpo do provedor.
 */
class OsrmClientObservabilityTest {

  private static final double LAT_O = -19.912345;
  private static final double LNG_O = -43.912345;

  MockRestServiceServer server;
  OsrmClient client;
  ListAppender<ILoggingEvent> logs;
  Logger logger;

  @BeforeEach
  void setUp() {
    RestClient.Builder builder = RestClient.builder();
    server = MockRestServiceServer.createServer(builder);
    client = new OsrmClient(builder.build(), "https://osrm.exemplo.invalid", "ua");
    logger = (Logger) LoggerFactory.getLogger(OsrmClient.class);
    logs = new ListAppender<>();
    logs.start();
    logger.addAppender(logs);
  }

  @AfterEach
  void tearDown() {
    logger.detachAppender(logs);
  }

  private List<ILoggingEvent> avisos() {
    return logs.list.stream().filter(e -> e.getLevel() == Level.WARN).toList();
  }

  private List<?> rota() {
    return client.route(LAT_O, LNG_O, -19.8, -43.8);
  }

  private void semDadosSensiveisNoLog() {
    for (ILoggingEvent e : logs.list) {
      assertThat(e.getFormattedMessage())
          .doesNotContain("osrm.exemplo")
          .doesNotContain("19.9123")
          .doesNotContain("43.9123")
          .doesNotContain("http");
    }
  }

  @Test
  @DisplayName("HTTP 200 + code=Ok com rota: resultado normal, sem aviso")
  void ok() {
    server
        .expect(r -> {})
        .andRespond(
            withSuccess(
                "{\"code\":\"Ok\",\"routes\":[{\"geometry\":{\"coordinates\":[[-43.9,-19.9],[-43.8,-19.8]]}}]}",
                MediaType.APPLICATION_JSON));

    assertThat(rota()).hasSize(2);
    assertThat(logs.list).isEmpty();
  }

  @Test
  @DisplayName("HTTP 200 + code=NoRoute: lista vazia, desfecho esperado, SEM aviso")
  void noRoute() {
    server
        .expect(r -> {})
        .andRespond(
            withSuccess(
                "{\"code\":\"NoRoute\",\"message\":\"sem rota\",\"routes\":[]}",
                MediaType.APPLICATION_JSON));

    assertThat(rota()).isEmpty();
    assertThat(logs.list).isEmpty();
  }

  @ParameterizedTest(
      name = "HTTP 200 + code={0}: lista vazia (inalterado) + UM aviso só com o código")
  @ValueSource(strings = {"InvalidQuery", "NoSegment", "TooBig", "InvalidValue", "NotImplemented"})
  void codeInesperadoNo200(String code) {
    server
        .expect(r -> {})
        .andRespond(
            withSuccess(
                "{\"code\":\"" + code + "\",\"message\":\"detalhe -19.9123 http://x\"}",
                MediaType.APPLICATION_JSON));

    assertThat(rota()).isEmpty();

    assertThat(avisos()).hasSize(1);
    assertThat(avisos().get(0).getFormattedMessage()).contains("code inesperado: " + code);
    semDadosSensiveisNoLog(); // nem a "message" do provedor, nem URL, nem coordenadas
  }

  @Test
  @DisplayName(
      "code com quebra de linha e valor enorme: sanitizado e truncado (sem forjar linha de log)")
  void codeMalicioso() {
    String malicioso = "X\\r\\nINFO forjado " + "y".repeat(200);
    server
        .expect(r -> {})
        .andRespond(withSuccess("{\"code\":\"" + malicioso + "\"}", MediaType.APPLICATION_JSON));

    assertThat(rota()).isEmpty();

    String msg = avisos().get(0).getFormattedMessage();
    assertThat(msg).doesNotContain("\n").doesNotContain("\r");
    assertThat(msg.length()).isLessThan(120);
  }

  @Test
  @DisplayName("HTTP 204: lista vazia (inalterado) + aviso de resposta sem corpo")
  void semConteudo204() {
    server.expect(r -> {}).andRespond(withStatus(HttpStatus.NO_CONTENT));

    assertThat(rota()).isEmpty();

    assertThat(avisos()).hasSize(1);
    assertThat(avisos().get(0).getFormattedMessage()).contains("sem corpo");
    semDadosSensiveisNoLog();
  }

  @Test
  @DisplayName("HTTP 200 com corpo vazio: lista vazia (inalterado) + aviso de resposta sem corpo")
  void corpoVazio200() {
    server.expect(r -> {}).andRespond(withSuccess("", MediaType.APPLICATION_JSON));

    assertThat(rota()).isEmpty();

    assertThat(avisos()).hasSize(1);
    assertThat(avisos().get(0).getFormattedMessage()).contains("sem corpo");
  }

  @Test
  @DisplayName(
      "HTTP 400 com code de erro: continua MapsProviderException genérica (sem aviso novo)")
  void http400ComCode() {
    server
        .expect(r -> {})
        .andRespond(
            withStatus(HttpStatus.BAD_REQUEST)
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"code\":\"InvalidQuery\",\"message\":\"x\"}"));

    assertThatThrownBy(this::rota)
        .isInstanceOf(MapsProviderException.class)
        .hasMessage("Não foi possível traçar a rota agora.");
    assertThat(avisos()).isEmpty();
    semDadosSensiveisNoLog();
  }

  @Test
  @DisplayName("JSON inválido: continua MapsProviderException genérica (sem aviso novo)")
  void jsonInvalido() {
    server.expect(r -> {}).andRespond(withSuccess("{nao e json", MediaType.APPLICATION_JSON));

    assertThatThrownBy(this::rota)
        .isInstanceOf(MapsProviderException.class)
        .hasMessage("Não foi possível traçar a rota agora.");
    assertThat(avisos()).isEmpty();
  }
}
