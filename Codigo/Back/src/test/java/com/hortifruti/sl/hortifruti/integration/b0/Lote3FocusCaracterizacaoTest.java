package com.hortifruti.sl.hortifruti.integration.b0;

import static com.hortifruti.sl.hortifruti.support.LoopbackHttp.desfecho;
import static org.assertj.core.api.Assertions.assertThat;

import com.hortifruti.sl.hortifruti.integration.focus.FocusFile;
import com.hortifruti.sl.hortifruti.integration.focus.FocusNfeApiClient;
import com.hortifruti.sl.hortifruti.integration.focus.FocusNfeRestClientConfig;
import com.hortifruti.sl.hortifruti.support.Caracterizacao;
import com.hortifruti.sl.hortifruti.support.LoopbackHttp;
import com.hortifruti.sl.hortifruti.support.LoopbackHttp.Falha;
import com.hortifruti.sl.hortifruti.support.RawBytesServer;
import com.hortifruti.sl.hortifruti.support.RecordingHttpServer.Requisicao;
import com.hortifruti.sl.hortifruti.support.RecordingHttpServer.Resposta;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Map;
import java.util.concurrent.Callable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.client.RestClient;

/**
 * B0, lote 3 — Focus NFe (emissão, consulta, cancelamento e download) contra sockets reais.
 * Política de retry vigente: POST = 1 tentativa; GET e DELETE = 2 em falha de rede; download = 1
 * (não passa pelo retry); HTTP 4xx/5xx nunca repete. Nenhuma chamada à Focus; nenhuma emissão real.
 * Fotografia em {@code b0/caracterizacao.tsv}.
 */
class Lote3FocusCaracterizacaoTest {

  private static final String TOKEN = "TEST_TOKEN_456";
  private static final String PAYLOAD = "{\"natureza_operacao\":\"x\"}";
  private static final String JUSTIFICATIVA = "Cancelamento de teste valido";

  /** Bean REAL de produção; os testes só trocam fábrica (prazos curtos) e destino. */
  private static final RestClient FOCUS = new FocusNfeRestClientConfig().focusNfeRestClient();

  private static FocusNfeApiClient focus(RestClient rest) {
    FocusNfeApiClient c = new FocusNfeApiClient(rest);
    ReflectionTestUtils.setField(c, "focusNfeToken", TOKEN);
    ReflectionTestUtils.setField(c, "focusNfeApiUrl", "https://focus.test");
    return c;
  }

  private static void rodar(String chave, LoopbackHttp lb, Callable<?> c) throws Exception {
    String d = desfecho(c);
    // GET/DELETE com falha de rede fazem 2 tentativas; espera as que o cliente despachou
    int noServidor = lb.aguardarServidor(lb.tentativas());
    Caracterizacao.conferir(chave, d + " | cliente=" + lb.tentativas() + " servidor=" + noServidor);
    assertThat(d).doesNotContain(TOKEN);
  }

  @ParameterizedTest(name = "POST emissão: {0}")
  @EnumSource(Falha.class)
  @DisplayName("FocusNfeApiClient.sendRequest (POST): desfecho por falha")
  void postPorFalha(Falha f) throws Exception {
    try (LoopbackHttp lb = new LoopbackHttp().comBase(FOCUS)) {
      FocusNfeApiClient c = focus(lb.restClient(f));
      rodar("focusPost." + f, lb, () -> c.sendRequest("ref1", PAYLOAD));
    }
  }

  @ParameterizedTest(name = "GET consulta: {0}")
  @EnumSource(Falha.class)
  @DisplayName("FocusNfeApiClient.sendGetRequest (GET): desfecho por falha")
  void getPorFalha(Falha f) throws Exception {
    try (LoopbackHttp lb = new LoopbackHttp().comBase(FOCUS)) {
      FocusNfeApiClient c = focus(lb.restClient(f));
      rodar("focusGet." + f, lb, () -> c.sendGetRequest("ref1", 0));
    }
  }

  @ParameterizedTest(name = "DELETE cancelamento: {0}")
  @EnumSource(Falha.class)
  @DisplayName("FocusNfeApiClient.cancelInvoice (DELETE): desfecho por falha")
  void deletePorFalha(Falha f) throws Exception {
    try (LoopbackHttp lb = new LoopbackHttp().comBase(FOCUS)) {
      FocusNfeApiClient c = focus(lb.restClient(f));
      rodar("focusDelete." + f, lb, () -> c.cancelInvoice("ref1", JUSTIFICATIVA));
    }
  }

  @ParameterizedTest(name = "download: {0}")
  @EnumSource(Falha.class)
  @DisplayName("FocusNfeApiClient.downloadFile: desfecho por falha")
  void downloadPorFalha(Falha f) throws Exception {
    try (LoopbackHttp lb = new LoopbackHttp().comBase(FOCUS)) {
      FocusNfeApiClient c = focus(lb.restClient(f));
      rodar("focusDownload." + f, lb, () -> c.downloadFile("/arquivos/nf.xml", FocusFile.XML));
    }
  }

  @Test
  @DisplayName(
      "Focus: erro com código/mensagem no corpo (already_processed, validação, texto puro)")
  void corpoDeErroDaFocus() throws Exception {
    String[][] casos = {
      {
        "focusDelete.ALREADY_PROCESSED",
        "422",
        "{\"codigo\":\"already_processed\",\"mensagem\":\"Nota já cancelada\"}"
      },
      {"focusDelete.MENSAGEM_JSON", "422", "{\"codigo\":\"x\",\"mensagem\":\"Prazo excedido\"}"},
      {"focusDelete.CORPO_TEXTO", "500", "erro cru do servidor"},
      {"focusDelete.CORPO_VAZIO", "500", ""},
    };
    for (String[] caso : casos) {
      try (LoopbackHttp lb = new LoopbackHttp().comBase(FOCUS)) {
        FocusNfeApiClient c =
            focus(lb.restClient(new Resposta(Integer.parseInt(caso[1]), Map.of(), caso[2])));
        rodar(caso[0], lb, () -> c.cancelInvoice("ref1", JUSTIFICATIVA));
      }
    }
  }

  @Test
  @DisplayName(
      "Focus: sucesso de POST/GET/DELETE — método, URL, headers, Basic e corpo; JSON repassado cru")
  void requisicoesDeSucesso() throws Exception {
    try (LoopbackHttp lb = new LoopbackHttp().comBase(FOCUS)) {
      FocusNfeApiClient c =
          focus(
              lb.restClient(
                  Resposta.json(202, "{\"ref\":\"ref1\",\"status\":\"processando_autorizacao\"}")));

      assertThat(c.sendRequest("ref1", PAYLOAD)).contains("processando_autorizacao");
      assertThat(c.sendGetRequest("ref1", 1)).contains("processando_autorizacao");
      assertThat(c.cancelInvoice("ref1", JUSTIFICATIVA)).contains("processando_autorizacao");

      var reqs = lb.servidor().requisicoes();
      assertThat(reqs).hasSize(3);
      Requisicao post = reqs.get(0);
      assertThat(post.metodo()).isEqualTo("POST");
      assertThat(post.uri()).isEqualTo("/v2/nfe?ref=ref1");
      assertThat(post.corpo()).isEqualTo(PAYLOAD);
      assertThat(post.header("Content-Type")).startsWith("application/json");
      String esperado =
          "Basic "
              + Base64.getEncoder().encodeToString((TOKEN + ":").getBytes(StandardCharsets.UTF_8));
      assertThat(post.header("Authorization")).isEqualTo(esperado);
      assertThat(reqs.get(1).metodo()).isEqualTo("GET");
      assertThat(reqs.get(1).uri()).isEqualTo("/v2/nfe/ref1?completa=1");
      assertThat(reqs.get(1).header("Authorization")).isEqualTo(esperado);
      assertThat(reqs.get(2).metodo()).isEqualTo("DELETE");
      assertThat(reqs.get(2).uri()).isEqualTo("/v2/nfe/ref1");
      assertThat(reqs.get(2).corpo()).isEqualTo("{\"justificativa\":\"" + JUSTIFICATIVA + "\"}");
      assertThat(reqs.get(2).header("Authorization")).isEqualTo(esperado);
    }
  }

  @Test
  @DisplayName("Focus: JSON inválido em HTTP 200 é repassado como texto (o cliente não parseia)")
  void jsonInvalidoEhRepassado() throws Exception {
    try (LoopbackHttp lb = new LoopbackHttp().comBase(FOCUS)) {
      FocusNfeApiClient c = focus(lb.restClient(Falha.JSON_INVALIDO_200));
      assertThat(c.sendRequest("ref1", PAYLOAD)).isEqualTo("{nao e json");
      assertThat(c.sendGetRequest("ref1", 0)).isEqualTo("{nao e json");
    }
  }

  @Test
  @DisplayName("Download: bytes binários (os 256 valores) chegam intactos e o Accept segue o tipo")
  void downloadBinarioIntacto() throws Exception {
    byte[] todos = new byte[256];
    for (int i = 0; i < 256; i++) {
      todos[i] = (byte) i;
    }
    try (RawBytesServer s = new RawBytesServer(todos, "application/pdf")) {
      FocusNfeApiClient c = focus(LoopbackHttp.restClientParaPorta(s.porta(), FOCUS));
      byte[] recebido = c.downloadFile("/arquivos/danfe.pdf", FocusFile.PDF);
      assertThat(recebido).isEqualTo(todos);
      assertThat(s.accept()).startsWith("application/pdf").contains("*/*");
    }
    for (FocusFile tipo : FocusFile.values()) {
      try (LoopbackHttp lb = new LoopbackHttp().comBase(FOCUS)) {
        FocusNfeApiClient c = focus(lb.restClient(Resposta.json(200, "<nfe/>")));
        c.downloadFile("/arquivos/x", tipo);
        String accept = lb.servidor().requisicoes().get(0).header("Accept");
        Caracterizacao.conferir("focusDownload.ACCEPT_" + tipo, accept);
      }
    }
  }

  @Test
  @DisplayName("Download: arquivo grande (5 MB) chega inteiro")
  void downloadGrande() throws Exception {
    byte[] grande = new byte[5_000_000];
    java.util.Arrays.fill(grande, (byte) 0x41);
    try (RawBytesServer s = new RawBytesServer(grande, "application/xml")) {
      FocusNfeApiClient c = focus(LoopbackHttp.restClientParaPorta(s.porta(), FOCUS));
      assertThat(c.downloadFile("/arquivos/grande.xml", FocusFile.XML)).hasSize(5_000_000);
    }
  }

  @org.junit.jupiter.api.Test
  @DisplayName("Focus: HTTP 400 (requisicao_invalida) em POST, GET, DELETE e download")
  void erro400() throws Exception {
    String corpo = "{\"codigo\":\"requisicao_invalida\",\"mensagem\":\"Parametro invalido\"}";
    String[] ops = {"focusPost", "focusGet", "focusDelete", "focusDownload"};
    for (String op : ops) {
      try (LoopbackHttp lb = new LoopbackHttp().comBase(FOCUS)) {
        FocusNfeApiClient c = focus(lb.restClient(Resposta.json(400, corpo)));
        Callable<?> chamada =
            switch (op) {
              case "focusPost" -> () -> c.sendRequest("ref1", PAYLOAD);
              case "focusGet" -> () -> c.sendGetRequest("ref1", 0);
              case "focusDelete" -> () -> c.cancelInvoice("ref1", JUSTIFICATIVA);
              default -> () -> c.downloadFile("/arquivos/nf.xml", FocusFile.XML);
            };
        rodar(op + ".HTTP_400", lb, chamada);
      }
    }
  }

  @org.junit.jupiter.api.Test
  @DisplayName("Focus: headers enviados por operação (Content-Type, Accept) e Basic em todas")
  void headersPorOperacao() throws Exception {
    try (LoopbackHttp lb = new LoopbackHttp().comBase(FOCUS)) {
      FocusNfeApiClient c = focus(lb.restClient(Resposta.json(200, "{\"status\":\"autorizado\"}")));
      c.sendRequest("ref1", PAYLOAD);
      c.sendGetRequest("ref1", 0);
      c.cancelInvoice("ref1", JUSTIFICATIVA);
      c.downloadFile("/arquivos/nf.xml", FocusFile.XML);
      String[] ops = {"POST", "GET", "DELETE", "DOWNLOAD"};
      var reqs = lb.servidor().requisicoes();
      assertThat(reqs).hasSize(4);
      for (int i = 0; i < 4; i++) {
        Requisicao r = reqs.get(i);
        // O download de arquivo NÃO envia Authorization (comportamento atual); as demais, Basic.
        if (i < 3) {
          assertThat(r.header("Authorization")).startsWith("Basic ");
        } else {
          assertThat(r.header("Authorization")).isNull();
        }
        Caracterizacao.conferir(
            "focusHeaders." + ops[i],
            r.metodo()
                + " "
                + r.uri()
                + " | ct="
                + r.header("Content-Type")
                + " | accept="
                + r.header("Accept"));
      }
    }
  }
}
