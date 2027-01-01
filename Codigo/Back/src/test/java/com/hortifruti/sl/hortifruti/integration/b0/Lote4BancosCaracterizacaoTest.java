package com.hortifruti.sl.hortifruti.integration.b0;

import static com.hortifruti.sl.hortifruti.support.LoopbackHttp.desfecho;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockingDetails;
import static org.mockito.Mockito.when;

import com.hortifruti.sl.hortifruti.config.ssl.NoPostStatusRetryStrategy;
import com.hortifruti.sl.hortifruti.integration.bb.BBExtratoClient;
import com.hortifruti.sl.hortifruti.integration.bb.BBToken;
import com.hortifruti.sl.hortifruti.integration.sicoob.BilletHttpClient;
import com.hortifruti.sl.hortifruti.integration.sicoob.EgressIpLogger;
import com.hortifruti.sl.hortifruti.integration.sicoob.SicoobExtratoClient;
import com.hortifruti.sl.hortifruti.integration.sicoob.SicoobToken;
import com.hortifruti.sl.hortifruti.support.Caracterizacao;
import com.hortifruti.sl.hortifruti.support.LoopbackHttp;
import com.hortifruti.sl.hortifruti.support.LoopbackHttp.Falha;
import com.hortifruti.sl.hortifruti.support.RecordingHttpServer.Requisicao;
import com.hortifruti.sl.hortifruti.support.RecordingHttpServer.Resposta;
import java.util.Map;
import java.util.concurrent.Callable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.ObjectMapper;

/**
 * B0, lote 4 — BB, Sicoob e boleto (Billet) contra sockets reais, com transporte Apache HttpClient
 * 5 e a estratégia de retry PADRÃO da biblioteca (como no {@code MtlsRestClientFactory}). O mTLS em
 * si e o comportamento do pool estão em {@code MtlsApacheBehaviorCharacterizationTest}. {@code
 * cliente=} conta chamadas ao RestClient; {@code servidor=} o que de fato chegou (inclui o reenvio
 * interno do Apache); {@code invalidate=} quantas vezes o token foi invalidado (retry de 401 da
 * aplicação). Fotografia em {@code b0/caracterizacao.tsv}.
 */
class Lote4BancosCaracterizacaoTest {

  private static final ObjectMapper MAPPER = new ObjectMapper();
  private static final String ENVELOPE =
      "{\"mensagens\":[],\"resultado\":{\"saldoAtual\":\"10,00\",\"transacoes\":[]}}";

  private static BBToken bbTokenReal(RestClient rest) {
    BBToken t = new BBToken(rest, MAPPER);
    ReflectionTestUtils.setField(t, "ambiente", "hml");
    ReflectionTestUtils.setField(t, "basicAuth", "BASE64CRED");
    ReflectionTestUtils.setField(t, "scope", "extrato-info");
    return t;
  }

  private static BBExtratoClient bbExtrato(RestClient rest, BBToken token) {
    BBExtratoClient c = new BBExtratoClient(rest, token, MAPPER);
    ReflectionTestUtils.setField(c, "ambiente", "hml");
    ReflectionTestUtils.setField(c, "appKey", "KEY");
    ReflectionTestUtils.setField(c, "agencia", "00001234");
    ReflectionTestUtils.setField(c, "conta", "000005678");
    ReflectionTestUtils.setField(c, "mciteste", "MCI");
    return c;
  }

  private static SicoobToken sicoobTokenReal(RestClient rest) {
    EgressIpLogger egress = mock(EgressIpLogger.class);
    when(egress.currentEgressIp()).thenReturn("0.0.0.0");
    SicoobToken t = new SicoobToken(rest, MAPPER, egress);
    ReflectionTestUtils.setField(t, "clientId", "cid");
    ReflectionTestUtils.setField(t, "authUrl", "https://auth.sicoob.test/token");
    ReflectionTestUtils.setField(t, "scope", "cobranca_boletos_consultar");
    return t;
  }

  private static SicoobExtratoClient sicoobExtrato(RestClient rest, SicoobToken token) {
    SicoobExtratoClient c = new SicoobExtratoClient(rest, token, MAPPER);
    ReflectionTestUtils.setField(c, "apiUrl", "https://api.sicoob.test");
    ReflectionTestUtils.setField(c, "clientId", "cid");
    return c;
  }

  private static BilletHttpClient billet(RestClient rest, SicoobToken token) throws Exception {
    BilletHttpClient c = new BilletHttpClient(rest, token, MAPPER);
    ReflectionTestUtils.setField(c, "apiUrl", "https://api.sicoob.test");
    return c;
  }

  private static long invalidacoes(Object mock) {
    return mockingDetails(mock).getInvocations().stream()
        .filter(i -> i.getMethod().getName().equals("invalidateToken"))
        .count();
  }

  private static void rodar(String chave, LoopbackHttp lb, Callable<?> c, Object tokenMock)
      throws Exception {
    String d = desfecho(c);
    int noServidor = lb.aguardarServidor(lb.tentativas());
    String inv = tokenMock == null ? "" : " invalidate=" + invalidacoes(tokenMock);
    Caracterizacao.conferir(
        chave, d + " | cliente=" + lb.tentativas() + " servidor=" + noServidor + inv);
  }

  // ---------------------------------------------------------------- BB
  @ParameterizedTest(name = "BBToken: {0}")
  @EnumSource(Falha.class)
  @DisplayName("BBToken: desfecho por falha")
  void bbTokenPorFalha(Falha f) throws Exception {
    try (LoopbackHttp lb = new LoopbackHttp(true)) {
      BBToken t = bbTokenReal(lb.restClient(f));
      rodar("bbToken." + f, lb, t::getAccessToken, null);
    }
  }

  @ParameterizedTest(name = "BBExtrato: {0}")
  @EnumSource(Falha.class)
  @DisplayName("BBExtratoClient: desfecho por falha")
  void bbExtratoPorFalha(Falha f) throws Exception {
    try (LoopbackHttp lb = new LoopbackHttp(true)) {
      BBToken token = mock(BBToken.class);
      when(token.getAccessToken()).thenReturn("t1");
      BBExtratoClient c = bbExtrato(lb.restClient(f), token);
      rodar("bbExtrato." + f, lb, () -> c.getExtratoPage(1, "01052025", "31052025"), token);
    }
  }

  // ---------------------------------------------------------------- Sicoob
  @ParameterizedTest(name = "SicoobToken: {0}")
  @EnumSource(Falha.class)
  @DisplayName("SicoobToken: desfecho por falha")
  void sicoobTokenPorFalha(Falha f) throws Exception {
    try (LoopbackHttp lb = new LoopbackHttp(true)) {
      SicoobToken t = sicoobTokenReal(lb.restClient(f));
      rodar("sicoobToken." + f, lb, t::getAccessToken, null);
    }
  }

  @ParameterizedTest(name = "SicoobExtrato: {0}")
  @EnumSource(Falha.class)
  @DisplayName("SicoobExtratoClient: desfecho por falha")
  void sicoobExtratoPorFalha(Falha f) throws Exception {
    try (LoopbackHttp lb = new LoopbackHttp(true)) {
      SicoobToken token = mock(SicoobToken.class);
      when(token.getAccessToken()).thenReturn("t1");
      SicoobExtratoClient c = sicoobExtrato(lb.restClient(f), token);
      rodar("sicoobExtrato." + f, lb, () -> c.getExtrato(1, 2025, 9L, null, null), token);
    }
  }

  // ---------------------------------------------------------------- Billet
  @ParameterizedTest(name = "Billet GET: {0}")
  @EnumSource(Falha.class)
  @DisplayName("BilletHttpClient.get: desfecho por falha")
  void billetGetPorFalha(Falha f) throws Exception {
    try (LoopbackHttp lb =
        new LoopbackHttp(true).comEstrategiaDeRetry(new NoPostStatusRetryStrategy())) {
      SicoobToken token = mock(SicoobToken.class);
      when(token.getAccessToken()).thenReturn("t1");
      BilletHttpClient c = billet(lb.restClient(f), token);
      rodar("billetGet." + f, lb, () -> c.get("/boletos/1"), token);
    }
  }

  @ParameterizedTest(name = "Billet POST: {0}")
  @EnumSource(Falha.class)
  @DisplayName("BilletHttpClient.post: desfecho por falha")
  void billetPostPorFalha(Falha f) throws Exception {
    try (LoopbackHttp lb =
        new LoopbackHttp(true).comEstrategiaDeRetry(new NoPostStatusRetryStrategy())) {
      SicoobToken token = mock(SicoobToken.class);
      when(token.getAccessToken()).thenReturn("t1");
      BilletHttpClient c = billet(lb.restClient(f), token);
      rodar("billetPost." + f, lb, () -> c.post("/boletos", Map.of("seuNumero", "1")), token);
    }
  }

  @ParameterizedTest(name = "Billet DELETE: {0}")
  @EnumSource(Falha.class)
  @DisplayName("BilletHttpClient.delete: desfecho por falha")
  void billetDeletePorFalha(Falha f) throws Exception {
    try (LoopbackHttp lb =
        new LoopbackHttp(true).comEstrategiaDeRetry(new NoPostStatusRetryStrategy())) {
      SicoobToken token = mock(SicoobToken.class);
      when(token.getAccessToken()).thenReturn("t1");
      BilletHttpClient c = billet(lb.restClient(f), token);
      rodar("billetDelete." + f, lb, () -> c.delete("/boletos/1"), token);
    }
  }

  // ---------------------------------------------------------------- requisições de sucesso
  @Test
  @DisplayName("BB: token (Basic + form) e extrato (Bearer, app-key, mciteste) — requisições reais")
  void bbRequisicoes() throws Exception {
    try (LoopbackHttp lb = new LoopbackHttp(true)) {
      RestClient rest =
          lb.restClient(
              r ->
                  r.caminho().equals("/oauth/token")
                      ? Resposta.json(200, "{\"access_token\":\"abc\",\"expires_in\":600}")
                      : Resposta.json(200, "{\"listaLancamento\":[{\"a\":1}]}"));
      BBToken token = bbTokenReal(rest);
      BBExtratoClient extrato = bbExtrato(rest, token);

      assertThat(extrato.getExtratoPage(1, "01052025", "31052025").path("listaLancamento"))
          .hasSize(1);

      Requisicao t = lb.servidor().requisicoes().get(0);
      assertThat(t.metodo()).isEqualTo("POST");
      assertThat(t.header("Authorization")).isEqualTo("Basic BASE64CRED");
      assertThat(t.header("Content-Type")).startsWith("application/x-www-form-urlencoded");
      assertThat(t.corpo()).isEqualTo("grant_type=client_credentials&scope=extrato-info");
      Requisicao e = lb.servidor().requisicoes().get(1);
      assertThat(e.metodo()).isEqualTo("GET");
      assertThat(e.header("Authorization")).isEqualTo("Bearer abc");
      assertThat(e.header("x-br-com-bb-ipa-mciteste")).isEqualTo("MCI");
      assertThat(e.uri())
          .contains("/conta-corrente/agencia/1234/conta/5678")
          .contains("gw-dev-app-key=KEY")
          .contains("dataInicioSolicitacao=01052025");
    }
  }

  @Test
  @DisplayName(
      "Sicoob/Billet: token (form + Accept), extrato e boleto (Bearer, client_id) — requisições reais")
  void sicoobRequisicoes() throws Exception {
    try (LoopbackHttp lb = new LoopbackHttp(true)) {
      RestClient rest =
          lb.restClient(
              r ->
                  r.caminho().equals("/token")
                      ? Resposta.json(200, "{\"access_token\":\"abc\",\"expires_in\":3600}")
                      : Resposta.json(200, ENVELOPE));
      SicoobToken token = sicoobTokenReal(rest);
      SicoobExtratoClient extrato = sicoobExtrato(rest, token);
      BilletHttpClient billet = billet(rest, token);

      assertThat(extrato.getExtrato(5, 2025, 123L, 1, 15).saldoAtual()).isEqualTo("10,00");
      assertThat(billet.get("/boletos/1").at("/resultado/saldoAtual").asText()).isEqualTo("10,00");

      var reqs = lb.servidor().requisicoes();
      assertThat(reqs.get(0).corpo())
          .isEqualTo(
              "grant_type=client_credentials&client_id=cid&scope=cobranca_boletos_consultar");
      assertThat(reqs.get(0).header("Accept")).isEqualTo("application/json");
      assertThat(reqs.get(1).header("Authorization")).isEqualTo("Bearer abc");
      assertThat(reqs.get(1).header("client_id")).isEqualTo("cid");
      assertThat(reqs.get(1).uri())
          .isEqualTo(
              "/conta-corrente/v4/extrato/5/2025?numeroContaCorrente=123&diaInicial=1&diaFinal=15");
      assertThat(reqs.get(2).header("Authorization")).isEqualTo("Bearer abc");
      assertThat(reqs.get(2).header("Accept")).isEqualTo("application/json");
    }
  }

  @Test
  @DisplayName("Erro HTTP SEM corpo: a mensagem cai no texto do próprio framework")
  void erroSemCorpo() throws Exception {
    for (int status : new int[] {500, 503}) {
      try (LoopbackHttp lb =
          new LoopbackHttp(true).comEstrategiaDeRetry(new NoPostStatusRetryStrategy())) {
        SicoobToken token = mock(SicoobToken.class);
        when(token.getAccessToken()).thenReturn("t1");
        BilletHttpClient c = billet(lb.restClient(new Resposta(status, Map.of(), "")), token);
        rodar("billetGet.SEM_CORPO_" + status, lb, () -> c.get("/boletos/1"), token);
      }
      try (LoopbackHttp lb = new LoopbackHttp(true)) {
        SicoobToken t = sicoobTokenReal(lb.restClient(new Resposta(status, Map.of(), "")));
        rodar("sicoobToken.SEM_CORPO_" + status, lb, t::getAccessToken, null);
      }
    }
  }
}
