package com.hortifruti.sl.hortifruti.integration.bb;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.hortifruti.sl.hortifruti.exception.bb.BBApiException;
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

/** Contrato OAuth do Banco do Brasil contra servidor simulado (nenhuma chamada real). */
class BBTokenContractTest {

  private static final String HML = "https://oauth.hm.bb.com.br/oauth/token";
  private static final String PROD = "https://oauth.bb.com.br/oauth/token";

  MockRestServiceServer server;
  BBToken token;

  @BeforeEach
  void setUp() {
    RestClient.Builder builder = RestClient.builder();
    server = MockRestServiceServer.bindTo(builder).build();
    RestClient restClient = builder.build();
    token = new BBToken(restClient, new ObjectMapper());
    ReflectionTestUtils.setField(token, "ambiente", "hml");
    ReflectionTestUtils.setField(token, "basicAuth", "BASE64CRED");
    ReflectionTestUtils.setField(token, "scope", "extrato-info");
  }

  @Test
  @DisplayName(
      "POST form client_credentials + scope na URL do ambiente, com Authorization Basic; token em cache")
  void obtemECacheia() {
    LinkedMultiValueMap<String, String> form = new LinkedMultiValueMap<>();
    form.add("grant_type", "client_credentials");
    form.add("scope", "extrato-info");
    server
        .expect(ExpectedCount.once(), requestTo(HML))
        .andExpect(method(HttpMethod.POST))
        .andExpect(header("Authorization", "Basic BASE64CRED"))
        .andExpect(header("Content-Type", "application/x-www-form-urlencoded"))
        .andExpect(content().formData(form))
        .andRespond(
            withSuccess(
                "{\"access_token\":\"abc\",\"expires_in\":600}", MediaType.APPLICATION_JSON));

    assertThat(token.getAccessToken()).isEqualTo("abc");
    assertThat(token.getAccessToken()).isEqualTo("abc");
    server.verify();
  }

  @Test
  @DisplayName("produção usa a URL de produção; escopo em branco não é enviado")
  void producaoESemEscopo() {
    ReflectionTestUtils.setField(token, "ambiente", "prod");
    ReflectionTestUtils.setField(token, "scope", " ");
    LinkedMultiValueMap<String, String> form = new LinkedMultiValueMap<>();
    form.add("grant_type", "client_credentials");
    server
        .expect(requestTo(PROD))
        .andExpect(content().formData(form))
        .andRespond(withSuccess("{\"access_token\":\"p\"}", MediaType.APPLICATION_JSON));

    assertThat(token.getAccessToken()).isEqualTo("p");
  }

  @Test
  @DisplayName("invalidateToken e margem de 30s forçam renovação; expires_in ausente assume 600s")
  void renovacao() {
    server
        .expect(requestTo(HML))
        .andRespond(
            withSuccess("{\"access_token\":\"t1\",\"expires_in\":10}", MediaType.APPLICATION_JSON));
    server
        .expect(requestTo(HML))
        .andRespond(withSuccess("{\"access_token\":\"t2\"}", MediaType.APPLICATION_JSON));

    assertThat(token.getAccessToken()).isEqualTo("t1");
    assertThat(token.getAccessToken()).isEqualTo("t2"); // t1 expira em <30s: renovado
    assertThat(token.getAccessToken()).isEqualTo("t2"); // 600s padrão: reutilizado
    server.verify();

    server.reset();
    server
        .expect(requestTo(HML))
        .andRespond(withSuccess("{\"access_token\":\"t3\"}", MediaType.APPLICATION_JSON));
    token.invalidateToken();
    assertThat(token.getAccessToken()).isEqualTo("t3");
  }

  @Test
  @DisplayName("respostas inválidas: vazia, sem access_token e JSON quebrado")
  void respostasInvalidas() {
    server.expect(requestTo(HML)).andRespond(withSuccess(" ", MediaType.APPLICATION_JSON));
    assertThatThrownBy(token::getAccessToken)
        .isInstanceOf(BBApiException.class)
        .hasMessage("Resposta de token vazia da API do BB.");

    server.reset();
    server.expect(requestTo(HML)).andRespond(withSuccess("{\"x\":1}", MediaType.APPLICATION_JSON));
    assertThatThrownBy(token::getAccessToken)
        .hasMessage("Resposta de token da API do BB sem access_token.");

    server.reset();
    server.expect(requestTo(HML)).andRespond(withSuccess("{quebrado", MediaType.APPLICATION_JSON));
    assertThatThrownBy(token::getAccessToken)
        .hasMessage("Erro ao interpretar resposta de token da API do BB.");
  }

  @Test
  @DisplayName("erro HTTP, timeout e ambiente inválido viram BBApiException de mensagem estável")
  void errosETimeout() {
    server.expect(requestTo(HML)).andRespond(withStatus(HttpStatus.UNAUTHORIZED));
    assertThatThrownBy(token::getAccessToken)
        .isInstanceOf(BBApiException.class)
        .hasMessage("Falha ao autenticar com a API do BB.");

    server.reset();
    server.expect(requestTo(HML)).andRespond(withException(new IOException("timeout")));
    assertThatThrownBy(token::getAccessToken)
        .hasMessage("Erro inesperado ao autenticar com a API do BB.");

    ReflectionTestUtils.setField(token, "ambiente", "xxx");
    assertThatThrownBy(token::getAccessToken).hasMessageContaining("bb.ambiente inválido");
  }
}
