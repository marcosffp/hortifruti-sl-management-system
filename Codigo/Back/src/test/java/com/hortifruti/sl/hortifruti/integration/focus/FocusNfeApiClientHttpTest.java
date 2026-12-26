package com.hortifruti.sl.hortifruti.integration.focus;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.hortifruti.sl.hortifruti.exception.invoice.InvoiceAlreadyCancelledException;
import com.hortifruti.sl.hortifruti.exception.invoice.InvoiceException;
import java.io.IOException;
import java.net.SocketTimeoutException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestTemplate;

/**
 * Testes HTTP do {@link FocusNfeApiClient} contra um servidor simulado ({@link
 * MockRestServiceServer}) — nenhuma chamada real à Focus NFe. Simula sucesso, erro HTTP, timeout,
 * perda de resposta e o reenvio de rede, e prova que o reenvio usa a MESMA ref (base da
 * idempotência) e que erros HTTP NÃO são reenviados.
 *
 * <p>Limite: o servidor simulado não reproduz uma resposta que chega "tarde demais" depois do
 * timeout do cliente; o efeito dela (operação processada, resposta perdida) é coberto pela
 * reconciliação em {@code IssueInvoiceCharacterizationTest} e no teste MySQL.
 */
class FocusNfeApiClientHttpTest {

  private static final String BASE = "https://focus.test";
  private static final String PAYLOAD = "{\"natureza_operacao\":\"x\"}";

  MockRestServiceServer server;
  FocusNfeApiClient client;

  @BeforeEach
  void setUp() {
    RestTemplate restTemplate = new RestTemplate();
    server = MockRestServiceServer.bindTo(restTemplate).ignoreExpectOrder(false).build();
    client = new FocusNfeApiClient(restTemplate);
    ReflectionTestUtils.setField(client, "focusNfeToken", "token-de-teste");
    ReflectionTestUtils.setField(client, "focusNfeApiUrl", BASE);
  }

  @Test
  @DisplayName(
      "POST de emissão com sucesso envia a ref na URL e autenticação Basic (token nunca no corpo/URL)")
  void emissaoComSucesso() {
    server
        .expect(requestTo(BASE + "/v2/nfe?ref=abc"))
        .andExpect(method(HttpMethod.POST))
        .andExpect(content().string(PAYLOAD))
        .andExpect(
            org.springframework.test.web.client.match.MockRestRequestMatchers.header(
                "Authorization", org.hamcrest.Matchers.startsWith("Basic ")))
        .andRespond(
            withSuccess(
                "{\"ref\":\"abc\",\"status\":\"processando_autorizacao\"}",
                MediaType.APPLICATION_JSON));

    assertThat(client.sendRequest("abc", PAYLOAD)).contains("processando_autorizacao");
    server.verify();
  }

  @Test
  @DisplayName(
      "Timeout de leitura no 1º POST: reenvia UMA vez a MESMA ref e mesmo corpo (idempotência por ref)")
  void timeoutReenviaUmaVezComAMesmaRef() {
    server
        .expect(requestTo(BASE + "/v2/nfe?ref=abc"))
        .andRespond(withException(new SocketTimeoutException("Read timed out")));
    server
        .expect(requestTo(BASE + "/v2/nfe?ref=abc"))
        .andExpect(content().string(PAYLOAD))
        .andRespond(
            withSuccess("{\"ref\":\"abc\",\"status\":\"autorizado\"}", MediaType.APPLICATION_JSON));

    assertThat(client.sendRequest("abc", PAYLOAD)).contains("autorizado");
    server.verify();
  }

  @Test
  @DisplayName(
      "Dois timeouts seguidos: falha com causa ResourceAccessException (desfecho INCERTO para o chamador)")
  void doisTimeoutsFalham() {
    server
        .expect(requestTo(BASE + "/v2/nfe?ref=abc"))
        .andRespond(withException(new IOException("reset")));
    server
        .expect(requestTo(BASE + "/v2/nfe?ref=abc"))
        .andRespond(withException(new IOException("reset")));

    assertThatThrownBy(() -> client.sendRequest("abc", PAYLOAD))
        .isInstanceOf(InvoiceException.class)
        .hasRootCauseInstanceOf(IOException.class)
        .hasCauseInstanceOf(ResourceAccessException.class);
    server.verify();
  }

  @Test
  @DisplayName(
      "Erro HTTP 4xx NÃO é reenviado (uma única requisição) e preserva a causa HttpClientErrorException")
  void erroHttpNaoEhReenviado() {
    server
        .expect(requestTo(BASE + "/v2/nfe?ref=abc"))
        .andRespond(
            withStatus(HttpStatus.UNPROCESSABLE_ENTITY)
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"codigo\":\"requisicao_invalida\",\"mensagem\":\"x\"}"));

    assertThatThrownBy(() -> client.sendRequest("abc", PAYLOAD))
        .isInstanceOf(InvoiceException.class)
        .hasCauseInstanceOf(HttpClientErrorException.class);
    server.verify(); // exatamente 1 requisição esperada e feita
  }

  @Test
  @DisplayName(
      "CONTRATO Focus: o 1º POST é processado mas a resposta se perde; o reenvio da MESMA ref recebe 422 already_processed => erro 4xx com a causa preservada (o chamador reconcilia por GET)")
  void reenvioAposRespostaPerdidaRecebe422() {
    server
        .expect(requestTo(BASE + "/v2/nfe?ref=abc"))
        .andRespond(withException(new SocketTimeoutException("lost")));
    server
        .expect(requestTo(BASE + "/v2/nfe?ref=abc"))
        .andRespond(
            withStatus(HttpStatus.UNPROCESSABLE_ENTITY)
                .contentType(MediaType.APPLICATION_JSON)
                .body(
                    "{\"codigo\":\"already_processed\",\"mensagem\":\"A nota fiscal já foi autorizada.\"}"));

    assertThatThrownBy(() -> client.sendRequest("abc", PAYLOAD))
        .isInstanceOf(InvoiceException.class)
        .hasCauseInstanceOf(HttpClientErrorException.class)
        .hasMessageContaining("já foi autorizada");
    server.verify();
  }

  @Test
  @DisplayName("Erro 5xx também não é reenviado pelo cliente (só falha de rede é)")
  void erro5xxNaoEhReenviado() {
    server
        .expect(requestTo(BASE + "/v2/nfe?ref=abc"))
        .andRespond(withStatus(HttpStatus.BAD_GATEWAY));

    assertThatThrownBy(() -> client.sendRequest("abc", PAYLOAD))
        .isInstanceOf(InvoiceException.class);
    server.verify();
  }

  @Test
  @DisplayName(
      "Consulta por ref inexistente: 404 preservado na cadeia de causas (base do 'comprovadamente não emitida')")
  void consulta404() {
    server
        .expect(requestTo(BASE + "/v2/nfe/abc?completa=1"))
        .andRespond(
            withStatus(HttpStatus.NOT_FOUND).contentType(MediaType.APPLICATION_JSON).body("{}"));

    Throwable erro =
        org.assertj.core.api.Assertions.catchThrowable(() -> client.sendGetRequest("abc", 1));

    assertThat(erro).isInstanceOf(InvoiceException.class);
    assertThat(erro.getCause()).isInstanceOf(HttpClientErrorException.NotFound.class);
  }

  @Test
  @DisplayName("Cancelamento: DELETE enviado com justificativa; resposta 'cancelado' devolvida")
  void cancelamento() {
    server
        .expect(requestTo(BASE + "/v2/nfe/abc"))
        .andExpect(method(HttpMethod.DELETE))
        .andExpect(
            content().string(org.hamcrest.Matchers.containsString("Cancelamento de teste valido")))
        .andRespond(withSuccess("{\"status\":\"cancelado\"}", MediaType.APPLICATION_JSON));

    assertThat(client.cancelInvoice("abc", "Cancelamento de teste valido")).contains("cancelado");
  }

  @Test
  @DisplayName("Cancelamento: código already_processed vira InvoiceAlreadyCancelledException")
  void cancelamentoJaProcessado() {
    server
        .expect(requestTo(BASE + "/v2/nfe/abc"))
        .andRespond(
            withStatus(HttpStatus.UNPROCESSABLE_ENTITY)
                .contentType(MediaType.APPLICATION_JSON)
                .body(
                    "{\"codigo\":\"already_processed\",\"mensagem\":\"A nota fiscal foi cancelada\"}"));

    assertThatThrownBy(() -> client.cancelInvoice("abc", "Cancelamento de teste valido"))
        .isInstanceOf(InvoiceAlreadyCancelledException.class);
  }

  @Test
  @DisplayName(
      "Cancelamento com timeout: reenvia o DELETE uma vez (idempotente: já cancelada vira already_processed)")
  void cancelamentoComTimeout() {
    server
        .expect(requestTo(BASE + "/v2/nfe/abc"))
        .andRespond(withException(new SocketTimeoutException("t")));
    server
        .expect(requestTo(BASE + "/v2/nfe/abc"))
        .andRespond(
            withSuccess("{\"status\":\"processando_cancelamento\"}", MediaType.APPLICATION_JSON));

    assertThat(client.cancelInvoice("abc", "Cancelamento de teste valido")).contains("processando");
    server.verify();
  }

  @Test
  @DisplayName("Token ausente falha antes de qualquer HTTP e a mensagem não vaza segredo")
  void tokenAusente() {
    ReflectionTestUtils.setField(client, "focusNfeToken", " ");

    assertThatThrownBy(() -> client.sendRequest("abc", PAYLOAD))
        .isInstanceOf(InvoiceException.class)
        .satisfies(e -> assertThat(e.getMessage()).doesNotContain("token-de-teste"));
    server.verify();
  }
}
