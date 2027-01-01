package com.hortifruti.sl.hortifruti.integration.sicoob;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.hortifruti.sl.hortifruti.dto.sicoob.SicoobExtratoResponse;
import com.hortifruti.sl.hortifruti.exception.sicoob.SicoobExtratoException;
import java.io.IOException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.client.ExpectedCount;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.ObjectMapper;

/** Contrato do extrato Sicoob (Conta Corrente v4) contra servidor simulado. */
class SicoobExtratoClientContractTest {

  private static final String API = "https://api.sicoob.test";
  private static final String URL = API + "/conta-corrente/v4/extrato/1/2025?numeroContaCorrente=9";
  private static final String ENVELOPE =
      "{\"mensagens\":[],\"resultado\":{\"saldoAtual\":\"10,00\",\"transacoes\":[]}}";

  MockRestServiceServer server;
  SicoobToken token = mock(SicoobToken.class);
  SicoobExtratoClient client;

  @BeforeEach
  void setUp() {
    RestClient.Builder builder = RestClient.builder();
    server = MockRestServiceServer.bindTo(builder).build();
    RestClient restClient = builder.build();
    client = new SicoobExtratoClient(restClient, token, new ObjectMapper());
    ReflectionTestUtils.setField(client, "apiUrl", API);
    ReflectionTestUtils.setField(client, "clientId", "cid");
    when(token.getAccessToken()).thenReturn("t1");
  }

  @Test
  @DisplayName("GET /conta-corrente/v4/extrato/{mes}/{ano} com conta, dias, Bearer e client_id")
  void requisicao() {
    server
        .expect(
            requestTo(
                API
                    + "/conta-corrente/v4/extrato/5/2025?numeroContaCorrente=123&diaInicial=1&diaFinal=15"))
        .andExpect(method(HttpMethod.GET))
        .andExpect(header("Authorization", "Bearer t1"))
        .andExpect(header("client_id", "cid"))
        .andExpect(header("Accept", "application/json"))
        .andRespond(withSuccess(ENVELOPE, MediaType.APPLICATION_JSON));

    SicoobExtratoResponse r = client.getExtrato(5, 2025, 123L, 1, 15);

    assertThat(r.saldoAtual()).isEqualTo("10,00");
    server.verify();
  }

  @Test
  @DisplayName("dias opcionais não vão na query")
  void semDias() {
    server
        .expect(requestTo(API + "/conta-corrente/v4/extrato/1/2025?numeroContaCorrente=9"))
        .andRespond(withSuccess(ENVELOPE, MediaType.APPLICATION_JSON));
    client.getExtrato(1, 2025, 9L, null, null);
    server.verify();
  }

  @Test
  @DisplayName("token válido: uma requisição, sem renovação")
  void tokenValidoNaoRenova() {
    server
        .expect(ExpectedCount.once(), requestTo(URL))
        .andExpect(header("Authorization", "Bearer t1"))
        .andRespond(withSuccess(ENVELOPE, MediaType.APPLICATION_JSON));

    client.getExtrato(1, 2025, 9L, null, null);

    verify(token, never()).invalidateToken();
    server.verify();
  }

  @Test
  @DisplayName("401: invalida o token, repete UMA vez com o novo Bearer e a mesma requisição")
  void renovaTokenEm401EReenviaARequisicao() {
    when(token.getAccessToken()).thenReturn("t1", "t2");
    server
        .expect(ExpectedCount.once(), requestTo(URL))
        .andExpect(method(HttpMethod.GET))
        .andExpect(header("Authorization", "Bearer t1"))
        .andExpect(header("client_id", "cid"))
        .andRespond(withStatus(HttpStatus.UNAUTHORIZED));
    server
        .expect(ExpectedCount.once(), requestTo(URL))
        .andExpect(method(HttpMethod.GET))
        .andExpect(header("Authorization", "Bearer t2"))
        .andExpect(header("client_id", "cid"))
        .andRespond(withSuccess(ENVELOPE, MediaType.APPLICATION_JSON));

    client.getExtrato(1, 2025, 9L, null, null);

    verify(token, times(1)).invalidateToken();
    server.verify();
  }

  @Test
  @DisplayName("401 também na repetição: falha, sem terceira tentativa e sem nova renovação")
  void segundoUnauthorizedFalha() {
    when(token.getAccessToken()).thenReturn("t1", "t2", "t3");
    server
        .expect(ExpectedCount.times(2), requestTo(URL))
        .andRespond(withStatus(HttpStatus.UNAUTHORIZED));

    assertThatThrownBy(() -> client.getExtrato(1, 2025, 9L, null, null))
        .isInstanceOf(SicoobExtratoException.class)
        .hasMessage("Falha ao consultar o extrato na API do Sicoob.");
    verify(token, times(1)).invalidateToken();
    server.verify();
  }

  @Test
  @DisplayName("falha ao renovar o token após 401: propaga a falha do token, sem nova requisição")
  void falhaNaRenovacao() {
    when(token.getAccessToken())
        .thenReturn("t1")
        .thenThrow(
            new com.hortifruti.sl.hortifruti.exception.billet.BilletException(
                "token indisponivel"));
    server
        .expect(ExpectedCount.once(), requestTo(URL))
        .andRespond(withStatus(HttpStatus.UNAUTHORIZED));

    assertThatThrownBy(() -> client.getExtrato(1, 2025, 9L, null, null))
        .isInstanceOf(com.hortifruti.sl.hortifruti.exception.billet.BilletException.class)
        .hasMessage("token indisponivel");
    server.verify();
  }

  @Test
  @DisplayName("403 e 500 não renovam o token nem repetem")
  void outrosErrosNaoRenovam() {
    server
        .expect(ExpectedCount.once(), requestTo(URL))
        .andRespond(withStatus(HttpStatus.FORBIDDEN));
    assertThatThrownBy(() -> client.getExtrato(1, 2025, 9L, null, null))
        .isInstanceOf(SicoobExtratoException.class);

    server.reset();
    server
        .expect(ExpectedCount.once(), requestTo(URL))
        .andRespond(withStatus(HttpStatus.INTERNAL_SERVER_ERROR));
    assertThatThrownBy(() -> client.getExtrato(1, 2025, 9L, null, null))
        .isInstanceOf(SicoobExtratoException.class);

    verify(token, never()).invalidateToken();
  }

  @Test
  @DisplayName("timeout não renova o token nem repete")
  void timeoutNaoRenova() {
    server
        .expect(ExpectedCount.once(), requestTo(URL))
        .andRespond(withException(new IOException("Read timed out")));

    assertThatThrownBy(() -> client.getExtrato(1, 2025, 9L, null, null))
        .isInstanceOf(SicoobExtratoException.class);
    verify(token, never()).invalidateToken();
    server.verify();
  }

  @Test
  @DisplayName(
      "erros: HTTP, rede, envelope sem resultado e JSON inválido viram SicoobExtratoException")
  void erros() {
    String url = API + "/conta-corrente/v4/extrato/1/2025?numeroContaCorrente=9";
    server.expect(requestTo(url)).andRespond(withStatus(HttpStatus.INTERNAL_SERVER_ERROR));
    assertThatThrownBy(() -> client.getExtrato(1, 2025, 9L, null, null))
        .isInstanceOf(SicoobExtratoException.class)
        .hasMessage("Falha ao consultar o extrato na API do Sicoob.");

    server.reset();
    server.expect(requestTo(url)).andRespond(withException(new IOException("t")));
    assertThatThrownBy(() -> client.getExtrato(1, 2025, 9L, null, null))
        .hasMessage("Erro de rede/TLS ao consultar o extrato do Sicoob.");

    server.reset();
    server
        .expect(requestTo(url))
        .andRespond(withSuccess("{\"mensagens\":[]}", MediaType.APPLICATION_JSON));
    assertThatThrownBy(() -> client.getExtrato(1, 2025, 9L, null, null))
        .hasMessageStartingWith("Resposta da API de Extrato do Sicoob sem campo 'resultado'");

    server.reset();
    server.expect(requestTo(url)).andRespond(withSuccess("{quebrado", MediaType.APPLICATION_JSON));
    assertThatThrownBy(() -> client.getExtrato(1, 2025, 9L, null, null))
        .hasMessage("Erro inesperado ao consultar o extrato do Sicoob.");
  }
}
