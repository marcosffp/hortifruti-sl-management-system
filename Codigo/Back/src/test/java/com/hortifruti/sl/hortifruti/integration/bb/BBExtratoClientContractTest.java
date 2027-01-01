package com.hortifruti.sl.hortifruti.integration.bb;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.headerDoesNotExist;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.hortifruti.sl.hortifruti.exception.bb.BBApiException;
import java.io.IOException;
import java.util.List;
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
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** Contrato do extrato do Banco do Brasil (API Extratos v2) contra servidor simulado. */
class BBExtratoClientContractTest {

  private static final String HML = "https://extratos.mtls.api.hm.bb.com.br/v2";
  private static final String PAGE1 =
      HML
          + "/conta-corrente/agencia/1234/conta/5678?gw-dev-app-key=KEY&numeroPaginaSolicitacao=%d"
          + "&quantidadeRegistroPaginaSolicitacao=120&dataInicioSolicitacao=01052025&dataFimSolicitacao=31052025";

  MockRestServiceServer server;
  BBToken token = mock(BBToken.class);
  BBExtratoClient client;

  @BeforeEach
  void setUp() {
    RestClient.Builder builder = RestClient.builder();
    server = MockRestServiceServer.bindTo(builder).build();
    RestClient restClient = builder.build();
    client = new BBExtratoClient(restClient, token, new ObjectMapper());
    ReflectionTestUtils.setField(client, "ambiente", "hml");
    ReflectionTestUtils.setField(client, "appKey", "KEY");
    ReflectionTestUtils.setField(client, "agencia", "00001234");
    ReflectionTestUtils.setField(client, "conta", "000005678");
    ReflectionTestUtils.setField(client, "mciteste", "MCI");
    when(token.getAccessToken()).thenReturn("t1");
  }

  @Test
  @DisplayName(
      "URL por ambiente, agência/conta sem zeros à esquerda, app-key, página, datas, Bearer e mciteste (hml)")
  void requisicao() {
    server
        .expect(requestTo(PAGE1.formatted(1)))
        .andExpect(method(HttpMethod.GET))
        .andExpect(header("Authorization", "Bearer t1"))
        .andExpect(header("x-br-com-bb-ipa-mciteste", "MCI"))
        .andRespond(withSuccess("{\"listaLancamento\":[{\"a\":1}]}", MediaType.APPLICATION_JSON));

    JsonNode body = client.getExtratoPage(1, "01052025", "31052025");

    assertThat(body.path("listaLancamento")).hasSize(1);
    server.verify();
  }

  @Test
  @DisplayName("produção: URL de produção e sem header mciteste")
  void producao() {
    ReflectionTestUtils.setField(client, "ambiente", "prod");
    server
        .expect(
            requestTo(
                "https://extratos.mtls.api.bb.com.br/v2/conta-corrente/agencia/1234/conta/5678"
                    + "?gw-dev-app-key=KEY&numeroPaginaSolicitacao=1&quantidadeRegistroPaginaSolicitacao=120"))
        .andExpect(headerDoesNotExist("x-br-com-bb-ipa-mciteste"))
        .andRespond(withSuccess("{}", MediaType.APPLICATION_JSON));

    client.getExtratoPage(1, null, null);
    server.verify();
  }

  @Test
  @DisplayName("período: percorre as páginas por numeroPaginaProximo e junta os lançamentos")
  void paginacao() {
    server
        .expect(requestTo(PAGE1.formatted(1)))
        .andRespond(
            withSuccess(
                "{\"listaLancamento\":[{\"n\":1}],\"numeroPaginaProximo\":2}",
                MediaType.APPLICATION_JSON));
    server
        .expect(requestTo(PAGE1.formatted(2)))
        .andRespond(
            withSuccess(
                "{\"listaLancamento\":[{\"n\":2}],\"numeroPaginaProximo\":0}",
                MediaType.APPLICATION_JSON));

    List<JsonNode> todos = client.getExtratoPeriodo("01052025", "31052025");

    assertThat(todos).extracting(n -> n.get("n").asInt()).containsExactly(1, 2);
    server.verify();
  }

  @Test
  @DisplayName("token válido: uma requisição, sem renovação")
  void tokenValidoNaoRenova() {
    server
        .expect(ExpectedCount.once(), requestTo(PAGE1.formatted(1)))
        .andExpect(header("Authorization", "Bearer t1"))
        .andRespond(withSuccess("{}", MediaType.APPLICATION_JSON));

    client.getExtratoPage(1, "01052025", "31052025");

    verify(token, never()).invalidateToken();
    server.verify();
  }

  @Test
  @DisplayName("401: invalida o token, repete UMA vez com o novo Bearer e a mesma requisição")
  void renovaTokenEm401EReenviaARequisicao() {
    when(token.getAccessToken()).thenReturn("t1", "t2");
    server
        .expect(ExpectedCount.once(), requestTo(PAGE1.formatted(1)))
        .andExpect(method(HttpMethod.GET))
        .andExpect(header("Authorization", "Bearer t1"))
        .andExpect(header("x-br-com-bb-ipa-mciteste", "MCI"))
        .andRespond(withStatus(HttpStatus.UNAUTHORIZED));
    server
        .expect(ExpectedCount.once(), requestTo(PAGE1.formatted(1)))
        .andExpect(method(HttpMethod.GET))
        .andExpect(header("Authorization", "Bearer t2"))
        .andExpect(header("x-br-com-bb-ipa-mciteste", "MCI"))
        .andRespond(withSuccess("{}", MediaType.APPLICATION_JSON));

    client.getExtratoPage(1, "01052025", "31052025");

    verify(token, times(1)).invalidateToken();
    server.verify();
  }

  @Test
  @DisplayName("401 também na repetição: falha, sem terceira tentativa e sem nova renovação")
  void segundoUnauthorizedFalha() {
    when(token.getAccessToken()).thenReturn("t1", "t2", "t3");
    server
        .expect(ExpectedCount.times(2), requestTo(PAGE1.formatted(1)))
        .andRespond(withStatus(HttpStatus.UNAUTHORIZED));

    assertThatThrownBy(() -> client.getExtratoPage(1, "01052025", "31052025"))
        .isInstanceOf(BBApiException.class)
        .hasMessage("Falha ao consultar o extrato na API do BB.");
    verify(token, times(1)).invalidateToken();
    server.verify();
  }

  @Test
  @DisplayName("falha ao renovar o token após 401: propaga a falha do token, sem nova requisição")
  void falhaNaRenovacao() {
    when(token.getAccessToken())
        .thenReturn("t1")
        .thenThrow(
            new com.hortifruti.sl.hortifruti.exception.bb.BBApiException("token indisponivel"));
    server
        .expect(ExpectedCount.once(), requestTo(PAGE1.formatted(1)))
        .andRespond(withStatus(HttpStatus.UNAUTHORIZED));

    assertThatThrownBy(() -> client.getExtratoPage(1, "01052025", "31052025"))
        .isInstanceOf(com.hortifruti.sl.hortifruti.exception.bb.BBApiException.class)
        .hasMessage("token indisponivel");
    server.verify();
  }

  @Test
  @DisplayName("403 e 500 não renovam o token nem repetem")
  void outrosErrosNaoRenovam() {
    server
        .expect(ExpectedCount.once(), requestTo(PAGE1.formatted(1)))
        .andRespond(withStatus(HttpStatus.FORBIDDEN));
    assertThatThrownBy(() -> client.getExtratoPage(1, "01052025", "31052025"))
        .isInstanceOf(BBApiException.class);

    server.reset();
    server
        .expect(ExpectedCount.once(), requestTo(PAGE1.formatted(1)))
        .andRespond(withStatus(HttpStatus.INTERNAL_SERVER_ERROR));
    assertThatThrownBy(() -> client.getExtratoPage(1, "01052025", "31052025"))
        .isInstanceOf(BBApiException.class);

    verify(token, never()).invalidateToken();
  }

  @Test
  @DisplayName("timeout não renova o token nem repete")
  void timeoutNaoRenova() {
    server
        .expect(ExpectedCount.once(), requestTo(PAGE1.formatted(1)))
        .andRespond(withException(new IOException("Read timed out")));

    assertThatThrownBy(() -> client.getExtratoPage(1, "01052025", "31052025"))
        .isInstanceOf(BBApiException.class);
    verify(token, never()).invalidateToken();
    server.verify();
  }

  @Test
  @DisplayName("erros: 404, 5xx, rede e JSON inválido viram BBApiException com mensagem estável")
  void erros() {
    String url = PAGE1.formatted(1);
    server.expect(requestTo(url)).andRespond(withStatus(HttpStatus.NOT_FOUND).body("sem conta"));
    assertThatThrownBy(() -> client.getExtratoPage(1, "01052025", "31052025"))
        .isInstanceOf(BBApiException.class)
        .hasMessage("Não foi possível localizar lançamentos para a conta configurada.");

    server.reset();
    server.expect(requestTo(url)).andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));
    assertThatThrownBy(() -> client.getExtratoPage(1, "01052025", "31052025"))
        .hasMessage("Falha ao consultar o extrato na API do BB.");

    server.reset();
    server.expect(requestTo(url)).andRespond(withException(new IOException("t")));
    assertThatThrownBy(() -> client.getExtratoPage(1, "01052025", "31052025"))
        .hasMessage("Erro inesperado ao consultar o extrato na API do BB.");

    server.reset();
    server.expect(requestTo(url)).andRespond(withSuccess("{quebrado", MediaType.APPLICATION_JSON));
    assertThatThrownBy(() -> client.getExtratoPage(1, "01052025", "31052025"))
        .hasMessage("Erro inesperado ao consultar o extrato na API do BB.");
  }

  @Test
  @DisplayName("ambiente inválido falha sem HTTP")
  void ambienteInvalido() {
    ReflectionTestUtils.setField(client, "ambiente", "xxx");
    assertThatThrownBy(() -> client.getExtratoPage(1, null, null))
        .isInstanceOf(BBApiException.class)
        .hasMessageContaining("bb.ambiente inválido");
  }
}
