package com.hortifruti.sl.hortifruti.integration.sicoob;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.hortifruti.sl.hortifruti.exception.billet.BilletException;
import java.io.IOException;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.client.ExpectedCount;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Contrato HTTP do cliente de cobrança do Sicoob contra servidor simulado (nenhuma chamada real).
 * Cobre método, URL, headers/Bearer, corpo, renovação de token em 401, erros, timeout e respostas
 * vazias. NÃO afirma nenhuma premissa ainda não comprovada (S1–S5): só o comportamento atual.
 */
class BilletHttpClientContractTest {

  private static final String API = "https://api.sicoob.test";

  MockRestServiceServer server;
  SicoobToken token = mock(SicoobToken.class);
  BilletHttpClient client;

  @BeforeEach
  void setUp() throws IOException {
    RestClient.Builder builder = RestClient.builder();
    server = MockRestServiceServer.bindTo(builder).build();
    RestClient restClient = builder.build();
    client = new BilletHttpClient(restClient, token, new ObjectMapper());
    ReflectionTestUtils.setField(client, "apiUrl", API);
    when(token.getAccessToken()).thenReturn("t1");
  }

  @Test
  @DisplayName("GET: URL = base + endpoint, Bearer, Accept e Content-Type JSON; corpo parseado")
  void get() throws IOException {
    server
        .expect(requestTo(API + "/cobranca-bancaria/v3/boletos?x=1"))
        .andExpect(method(HttpMethod.GET))
        .andExpect(header("Authorization", "Bearer t1"))
        .andExpect(header("Accept", "application/json"))
        .andExpect(header("Content-Type", "application/json"))
        .andRespond(withSuccess("{\"resultado\":{\"a\":1}}", MediaType.APPLICATION_JSON));

    JsonNode node = client.get("/cobranca-bancaria/v3/boletos?x=1");

    assertThat(node.at("/resultado/a").asInt()).isEqualTo(1);
    server.verify();
  }

  @Test
  @DisplayName("POST: corpo serializado como JSON; resposta parseada")
  void post() throws IOException {
    server
        .expect(requestTo(API + "/boletos"))
        .andExpect(method(HttpMethod.POST))
        .andExpect(content().json("{\"seuNumero\":\"123\"}"))
        .andRespond(withSuccess("{\"nossoNumero\":9}", MediaType.APPLICATION_JSON));

    assertThat(client.post("/boletos", Map.of("seuNumero", "123")).get("nossoNumero").asInt())
        .isEqualTo(9);
  }

  @Test
  @DisplayName("postCancel: 204 devolve null; 200 com corpo devolve o JSON")
  void postCancel() throws IOException {
    server
        .expect(requestTo(API + "/boletos/1/baixar"))
        .andRespond(withStatus(HttpStatus.NO_CONTENT));
    assertThat(client.postCancel("/boletos/1/baixar", Map.of())).isNull();

    server.reset();
    server
        .expect(requestTo(API + "/boletos/2/baixar"))
        .andExpect(method(HttpMethod.POST))
        .andRespond(withSuccess("{\"ok\":true}", MediaType.APPLICATION_JSON));
    assertThat(client.postCancel("/boletos/2/baixar", Map.of()).get("ok").asBoolean()).isTrue();
  }

  @Test
  @DisplayName("401: invalida o token e repete UMA vez com o novo Bearer")
  void renovaTokenEm401() throws IOException {
    when(token.getAccessToken()).thenReturn("t1", "t2");
    server
        .expect(ExpectedCount.once(), requestTo(API + "/x"))
        .andExpect(header("Authorization", "Bearer t1"))
        .andRespond(withStatus(HttpStatus.UNAUTHORIZED));
    server
        .expect(ExpectedCount.once(), requestTo(API + "/x"))
        .andExpect(header("Authorization", "Bearer t2"))
        .andRespond(withSuccess("{\"ok\":1}", MediaType.APPLICATION_JSON));

    assertThat(client.get("/x").get("ok").asInt()).isEqualTo(1);
    verify(token).invalidateToken();
    server.verify();
  }

  @Test
  @DisplayName("401 duas vezes: BilletException 'após renovação de token' com o detalhe do Sicoob")
  void renovaTokenEFalha() throws IOException {
    server
        .expect(ExpectedCount.times(2), requestTo(API + "/x"))
        .andRespond(
            withStatus(HttpStatus.UNAUTHORIZED)
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"mensagens\":[{\"mensagem\":\"token invalido\"}]}"));

    assertThatThrownBy(() -> client.get("/x"))
        .isInstanceOf(BilletException.class)
        .hasMessage("Erro GET após renovação de token. Detalhe: token invalido");
    verify(token, times(1)).invalidateToken();
  }

  @Test
  @DisplayName(
      "4xx/5xx: não repete; mensagem traz o detalhe (mensagens[0], mensagem ou corpo); causa preservada")
  void errosHttp() {
    server
        .expect(ExpectedCount.once(), requestTo(API + "/a"))
        .andRespond(
            withStatus(HttpStatus.BAD_REQUEST)
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"mensagens\":[{\"mensagem\":\"nosso numero invalido\"}]}"));
    assertThatThrownBy(() -> client.get("/a"))
        .isInstanceOf(BilletException.class)
        .hasMessage("Erro ao realizar requisição GET ao Sicoob. Detalhe: nosso numero invalido")
        .hasCauseInstanceOf(org.springframework.web.client.HttpClientErrorException.class);

    server.reset();
    server
        .expect(requestTo(API + "/b"))
        .andRespond(
            withStatus(HttpStatus.UNPROCESSABLE_ENTITY)
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"mensagem\":\"ja baixado\"}"));
    assertThatThrownBy(() -> client.post("/b", Map.of()))
        .hasMessage("Erro ao realizar requisição POST ao Sicoob. Detalhe: ja baixado");

    server.reset();
    server
        .expect(requestTo(API + "/c"))
        .andRespond(withStatus(HttpStatus.BAD_GATEWAY).body("gateway ruim"));
    assertThatThrownBy(() -> client.get("/c"))
        .hasMessage("Erro ao realizar requisição GET ao Sicoob. Detalhe: gateway ruim")
        .hasCauseInstanceOf(org.springframework.web.client.HttpServerErrorException.class);
  }

  @Test
  @DisplayName(
      "timeout: BilletException genérica preservando ResourceAccessException (desfecho incerto)")
  void timeout() {
    server
        .expect(requestTo(API + "/x"))
        .andRespond(withException(new IOException("Read timed out")));

    assertThatThrownBy(() -> client.post("/x", Map.of()))
        .isInstanceOf(BilletException.class)
        .hasMessage("Erro inesperado ao realizar requisição POST.")
        .hasCauseInstanceOf(ResourceAccessException.class);
  }

  @Test
  @DisplayName("corpo JSON inválido: BilletException; corpo ausente em 2xx é tratado por método")
  void respostasInvalidasOuVazias() throws IOException {
    server
        .expect(requestTo(API + "/x"))
        .andRespond(withSuccess("{quebrado", MediaType.APPLICATION_JSON));
    assertThatThrownBy(() -> client.get("/x"))
        .isInstanceOf(BilletException.class)
        .hasMessage("Erro inesperado ao realizar requisição GET.");

    server.reset();
    server.expect(requestTo(API + "/vazio")).andRespond(withStatus(HttpStatus.OK));
    ResponseEntity<JsonNode> vazio = client.getWithResponse("/vazio");
    assertThat(vazio.getStatusCode().value()).isEqualTo(200);
    assertThat(vazio.getBody().isEmpty()).isTrue();
  }

  @Test
  @DisplayName("PUT e DELETE: método, Bearer e status devolvido ao chamador")
  void putEDelete() throws IOException {
    server
        .expect(requestTo(API + "/p"))
        .andExpect(method(HttpMethod.PUT))
        .andExpect(header("Authorization", "Bearer t1"))
        .andExpect(content().json("{\"a\":1}"))
        .andRespond(withSuccess("ok", MediaType.APPLICATION_JSON));
    server
        .expect(requestTo(API + "/d"))
        .andExpect(method(HttpMethod.DELETE))
        .andRespond(withStatus(HttpStatus.NO_CONTENT));

    assertThat(client.put("/p", Map.of("a", 1)).getStatusCode().value()).isEqualTo(200);
    assertThat(client.delete("/d").getStatusCode().value()).isEqualTo(204);
    server.verify();
  }
}
