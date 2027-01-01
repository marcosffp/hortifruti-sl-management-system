package com.hortifruti.sl.hortifruti.integration.sicoob;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.client.ExpectedCount;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.ObjectMapper;

/**
 * Contrato de autenticação OAuth do Sicoob contra servidor simulado. {@link EgressIpLogger} é
 * simulado para que NENHUMA consulta real de IP de saída aconteça no caminho de erro.
 */
class SicoobTokenContractTest {

  private static final String AUTH = "https://auth.sicoob.test/token";

  MockRestServiceServer server;
  SicoobToken token;

  @BeforeEach
  void setUp() {
    RestClient.Builder builder = RestClient.builder();
    server = MockRestServiceServer.bindTo(builder).build();
    RestClient restClient = builder.build();
    EgressIpLogger egress = mock(EgressIpLogger.class);
    when(egress.currentEgressIp()).thenReturn("0.0.0.0");
    token = new SicoobToken(restClient, new ObjectMapper(), egress);
    ReflectionTestUtils.setField(token, "clientId", "cid");
    ReflectionTestUtils.setField(token, "authUrl", AUTH);
    ReflectionTestUtils.setField(token, "scope", "cobranca_boletos_consultar");
  }

  @Test
  @DisplayName(
      "POST form client_credentials com client_id e o escopo configurado; token em cache na 2ª chamada")
  void obtemECacheia() {
    LinkedMultiValueMap<String, String> form = new LinkedMultiValueMap<>();
    form.add("grant_type", "client_credentials");
    form.add("client_id", "cid");
    form.add("scope", "cobranca_boletos_consultar");
    server
        .expect(ExpectedCount.once(), requestTo(AUTH))
        .andExpect(method(HttpMethod.POST))
        .andExpect(header("Content-Type", "application/x-www-form-urlencoded"))
        .andExpect(header("Accept", "application/json"))
        .andExpect(content().formData(form))
        .andRespond(
            withSuccess(
                "{\"access_token\":\"abc\",\"expires_in\":3600}", MediaType.APPLICATION_JSON));

    assertThat(token.getAccessToken()).isEqualTo("abc");
    assertThat(token.getAccessToken()).isEqualTo("abc");
    server.verify();
  }

  @Test
  @DisplayName("invalidateToken força nova autenticação")
  void invalidaERenova() {
    server
        .expect(requestTo(AUTH))
        .andRespond(
            withSuccess(
                "{\"access_token\":\"t1\",\"expires_in\":3600}", MediaType.APPLICATION_JSON));
    server
        .expect(requestTo(AUTH))
        .andRespond(withSuccess("{\"access_token\":\"t2\"}", MediaType.APPLICATION_JSON));

    assertThat(token.getAccessToken()).isEqualTo("t1");
    token.invalidateToken();
    assertThat(token.getAccessToken()).isEqualTo("t2");
    server.verify();
  }

  @Test
  @DisplayName("token que expira em menos de 30s é renovado (margem de segurança)")
  void margemDeExpiracao() {
    server
        .expect(requestTo(AUTH))
        .andRespond(
            withSuccess(
                "{\"access_token\":\"curto\",\"expires_in\":10}", MediaType.APPLICATION_JSON));
    server
        .expect(requestTo(AUTH))
        .andRespond(
            withSuccess(
                "{\"access_token\":\"novo\",\"expires_in\":3600}", MediaType.APPLICATION_JSON));

    assertThat(token.getAccessToken()).isEqualTo("curto");
    assertThat(token.getAccessToken()).isEqualTo("novo");
  }

  @Test
  @DisplayName("respostas inválidas: corpo vazio, sem access_token, JSON quebrado")
  void respostasInvalidas() {
    server.expect(requestTo(AUTH)).andRespond(withSuccess("  ", MediaType.APPLICATION_JSON));
    assertThatThrownBy(token::getAccessToken)
        .isInstanceOf(BilletException.class)
        .hasMessage("Resposta de token vazia do servidor.");

    server.reset();
    server.expect(requestTo(AUTH)).andRespond(withSuccess("{\"x\":1}", MediaType.APPLICATION_JSON));
    assertThatThrownBy(token::getAccessToken)
        .isInstanceOf(BilletException.class)
        .hasMessage("Token de acesso não encontrado na resposta.");

    server.reset();
    server.expect(requestTo(AUTH)).andRespond(withSuccess("{quebrado", MediaType.APPLICATION_JSON));
    assertThatThrownBy(token::getAccessToken)
        .isInstanceOf(BilletException.class)
        .hasMessageStartingWith("Erro inesperado ao obter token de acesso ao Sicoob: ");
  }

  @Test
  @DisplayName("HTTP 401 do servidor de autenticação: mensagem com status e error_description")
  void erroHttp() {
    server
        .expect(requestTo(AUTH))
        .andRespond(
            withStatus(HttpStatus.UNAUTHORIZED)
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"error\":\"invalid_client\",\"error_description\":\"cliente invalido\"}"));

    assertThatThrownBy(token::getAccessToken)
        .isInstanceOf(BilletException.class)
        .hasMessage(
            "Erro ao obter token de acesso ao Sicoob (HTTP 401). Detalhe: invalid_client cliente invalido");
  }

  @Test
  @DisplayName("timeout/TLS: mensagem identifica a causa e preserva a exceção original")
  void timeout() {
    server.expect(requestTo(AUTH)).andRespond(withException(new IOException("handshake")));

    assertThatThrownBy(token::getAccessToken)
        .isInstanceOf(BilletException.class)
        .hasMessage("Erro de rede/TLS ao obter token de acesso ao Sicoob (IOException).")
        .hasRootCauseInstanceOf(IOException.class);
  }
}
