package com.hortifruti.sl.hortifruti.integration.focus;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.hortifruti.sl.hortifruti.exception.invoice.InvoiceException;
import com.hortifruti.sl.hortifruti.support.RecordingHttpServer;
import com.hortifruti.sl.hortifruti.support.RecordingHttpServer.Resposta;
import java.net.ServerSocket;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.client.ResourceAccessException;

/**
 * Política de retry do {@link FocusNfeApiClient} com SOCKETS REAIS (loopback; nenhuma chamada à
 * Focus): conta quantas requisições o SERVIDOR recebeu. POST de emissão = 1 tentativa; GET e DELETE
 * = 2 (retry de rede preservado); respostas HTTP 4xx/5xx nunca são repetidas.
 */
class FocusNfeApiClientRetryPolicyTest {

  private static final String PAYLOAD = "{\"natureza_operacao\":\"x\"}";
  private static final String JUSTIFICATIVA = "Cancelamento de teste valido";

  private RecordingHttpServer servidor;

  @BeforeEach
  void setUp() throws Exception {
    servidor = RecordingHttpServer.iniciar();
  }

  @AfterEach
  void tearDown() {
    servidor.close();
  }

  private FocusNfeApiClient cliente(String baseUrl, int readTimeoutMs) {
    SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
    factory.setConnectTimeout(1_000);
    factory.setReadTimeout(readTimeoutMs);
    // bean REAL de produção (com seus interceptors); só troca a fábrica (prazos de teste)
    FocusNfeApiClient client =
        new FocusNfeApiClient(
            new FocusNfeRestClientConfig()
                .focusNfeRestClient()
                .mutate()
                .requestFactory(factory)
                .build());
    ReflectionTestUtils.setField(client, "focusNfeToken", "token-de-teste");
    ReflectionTestUtils.setField(client, "focusNfeApiUrl", baseUrl);
    return client;
  }

  private FocusNfeApiClient clienteLocal(int readTimeoutMs) {
    return cliente("http://localhost:" + servidor.porta(), readTimeoutMs);
  }

  private static Resposta lenta() {
    try {
      Thread.sleep(1_500);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
    return new Resposta(200, Map.of(), "{}");
  }

  private static String urlDePortaFechada() throws Exception {
    try (ServerSocket s = new ServerSocket(0)) {
      return "http://localhost:" + s.getLocalPort();
    }
  }

  @Test
  @DisplayName("POST bem-sucedido: 1 requisição, com a ref na URL e o corpo")
  void postBemSucedido() {
    servidor.padrao(
        r -> Resposta.json(202, "{\"ref\":\"abc\",\"status\":\"processando_autorizacao\"}"));

    assertThat(clienteLocal(1_000).sendRequest("abc", PAYLOAD)).contains("processando");

    assertThat(servidor.requisicoes()).hasSize(1);
    assertThat(servidor.requisicoes().get(0).uri()).isEqualTo("/v2/nfe?ref=abc");
    assertThat(servidor.requisicoes().get(0).corpo()).isEqualTo(PAYLOAD);
  }

  @Test
  @DisplayName("POST com read timeout real: o servidor recebe UMA requisição")
  void postReadTimeout() throws Exception {
    servidor.padrao(r -> lenta());

    assertThatThrownBy(() -> clienteLocal(300).sendRequest("abc", PAYLOAD))
        .isInstanceOf(InvoiceException.class)
        .hasCauseInstanceOf(ResourceAccessException.class)
        .hasRootCauseInstanceOf(java.net.SocketTimeoutException.class);

    Thread.sleep(2_000); // dá tempo de uma eventual 2ª requisição chegar ao servidor
    assertThat(servidor.requisicoes()).hasSize(1);
  }

  @Test
  @DisplayName("POST com connection refused: falha de imediato com ResourceAccessException")
  void postConexaoRecusada() throws Exception {
    FocusNfeApiClient fechado = cliente(urlDePortaFechada(), 1_000);

    assertThatThrownBy(() -> fechado.sendRequest("abc", PAYLOAD))
        .isInstanceOf(InvoiceException.class)
        .hasCauseInstanceOf(ResourceAccessException.class)
        .hasRootCauseInstanceOf(java.net.ConnectException.class);
  }

  @Test
  @DisplayName("GET com read timeout real: o servidor recebe DUAS requisições (retry preservado)")
  void getReadTimeoutTemRetry() throws Exception {
    servidor.padrao(r -> lenta());

    assertThatThrownBy(() -> clienteLocal(300).sendGetRequest("abc", 0))
        .isInstanceOf(InvoiceException.class)
        .hasCauseInstanceOf(ResourceAccessException.class);

    Thread.sleep(2_000);
    assertThat(servidor.requisicoes()).hasSize(2);
    assertThat(servidor.requisicoes()).allSatisfy(r -> assertThat(r.metodo()).isEqualTo("GET"));
  }

  @Test
  @DisplayName(
      "DELETE com read timeout real: o servidor recebe DUAS requisições (retry preservado)")
  void deleteReadTimeoutTemRetry() throws Exception {
    servidor.padrao(r -> lenta());

    assertThatThrownBy(() -> clienteLocal(300).cancelInvoice("abc", JUSTIFICATIVA))
        .isInstanceOf(InvoiceException.class)
        .hasCauseInstanceOf(ResourceAccessException.class);

    Thread.sleep(2_000);
    assertThat(servidor.requisicoes()).hasSize(2);
    assertThat(servidor.requisicoes()).allSatisfy(r -> assertThat(r.metodo()).isEqualTo("DELETE"));
  }

  @Test
  @DisplayName("HTTP 500 e 422 em POST, GET e DELETE: nunca repetidos (1 requisição cada)")
  void erroHttpNuncaRepete() {
    for (int status : new int[] {422, 500}) {
      servidor.padrao(r -> Resposta.json(status, "{\"codigo\":\"x\",\"mensagem\":\"y\"}"));
      int antes = servidor.requisicoes().size();

      assertThatThrownBy(() -> clienteLocal(1_000).sendRequest("abc", PAYLOAD))
          .isInstanceOf(InvoiceException.class);
      assertThat(servidor.requisicoes()).hasSize(antes + 1);

      assertThatThrownBy(() -> clienteLocal(1_000).sendGetRequest("abc", 0))
          .isInstanceOf(InvoiceException.class);
      assertThat(servidor.requisicoes()).hasSize(antes + 2);

      assertThatThrownBy(() -> clienteLocal(1_000).cancelInvoice("abc", JUSTIFICATIVA))
          .isInstanceOf(InvoiceException.class);
      assertThat(servidor.requisicoes()).hasSize(antes + 3);
    }
  }
}
