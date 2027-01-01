package com.hortifruti.sl.hortifruti.integration.b0;

import static com.hortifruti.sl.hortifruti.support.LoopbackHttp.desfecho;
import static org.assertj.core.api.Assertions.assertThat;

import com.hortifruti.sl.hortifruti.config.email.GenericRestClientConfig;
import com.hortifruti.sl.hortifruti.integration.gemini.GeminiApiClient;
import com.hortifruti.sl.hortifruti.integration.gemini.GeminiRestClientConfig;
import com.hortifruti.sl.hortifruti.integration.googlemaps.DistanceMatrixClient;
import com.hortifruti.sl.hortifruti.integration.openweather.OpenWeatherClient;
import com.hortifruti.sl.hortifruti.integration.whatsapp.UltraMsgClient;
import com.hortifruti.sl.hortifruti.support.Caracterizacao;
import com.hortifruti.sl.hortifruti.support.LoopbackHttp;
import com.hortifruti.sl.hortifruti.support.LoopbackHttp.Falha;
import com.hortifruti.sl.hortifruti.support.RecordingHttpServer.Requisicao;
import com.hortifruti.sl.hortifruti.support.RecordingHttpServer.Resposta;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.client.RestClient;

/**
 * B0, lote 1 — OpenWeather, Distance Matrix, UltraMsg e Gemini contra sockets reais (loopback) com
 * a URL real do provedor. Cada cenário registra o desfecho ATUAL (tipo e mensagem da exceção,
 * causas) e quantas requisições o cliente despachou/o servidor recebeu — base de equivalência da
 * migração para RestClient. Fotografia em {@code b0/caracterizacao.tsv}.
 */
class Lote1ClientesSimplesCaracterizacaoTest {

  private static final String SEGREDO = "TEST_SECRET_123";

  /** Beans REAIS de produção; os testes só trocam fábrica (prazos curtos) e destino. */
  private static final RestClient GENERICO = new GenericRestClientConfig().genericRestClient();

  private static final RestClient GEMINI = new GeminiRestClientConfig().geminiRestClient(30_000);

  // ---------------------------------------------------------------- fábricas
  private static OpenWeatherClient openWeather(RestClient rest) {
    OpenWeatherClient c = new OpenWeatherClient(rest);
    ReflectionTestUtils.setField(c, "apiKey", SEGREDO);
    ReflectionTestUtils.setField(c, "city", "Belo Horizonte");
    ReflectionTestUtils.setField(c, "units", "metric");
    ReflectionTestUtils.setField(c, "lang", "pt_br");
    ReflectionTestUtils.setField(c, "forecastUrl", "https://weather.test/forecast");
    return c;
  }

  private static DistanceMatrixClient distance(RestClient rest) {
    DistanceMatrixClient c = new DistanceMatrixClient(rest);
    ReflectionTestUtils.setField(c, "apiKey", SEGREDO);
    return c;
  }

  private static UltraMsgClient ultra(RestClient rest) {
    UltraMsgClient c = new UltraMsgClient(rest);
    ReflectionTestUtils.setField(c, "ultraMsgToken", "TEST_TOKEN_456");
    ReflectionTestUtils.setField(c, "instanceId", "instance1");
    ReflectionTestUtils.setField(c, "baseUrl", "https://api.ultramsg.test/");
    return c;
  }

  private static GeminiApiClient gemini(RestClient rest) {
    GeminiApiClient c = new GeminiApiClient(rest);
    ReflectionTestUtils.setField(c, "apiKey", SEGREDO);
    ReflectionTestUtils.setField(c, "model", "gemini-teste");
    return c;
  }

  /** Executa, espera o servidor e registra: desfecho + tentativas do cliente + requisições. */
  private static void rodar(String chave, LoopbackHttp lb, java.util.concurrent.Callable<?> c)
      throws Exception {
    String d = desfecho(c);
    int noServidor = lb.aguardarServidor(lb.tentativas());
    Caracterizacao.conferir(chave, d + " | cliente=" + lb.tentativas() + " servidor=" + noServidor);
    assertThat(d).doesNotContain(SEGREDO).doesNotContain("TEST_TOKEN_456");
  }

  // ---------------------------------------------------------------- OpenWeather
  @ParameterizedTest(name = "OpenWeather: {0}")
  @EnumSource(Falha.class)
  @DisplayName("OpenWeatherClient: desfecho por falha")
  void openWeatherPorFalha(Falha f) throws Exception {
    try (LoopbackHttp lb = new LoopbackHttp().comBase(GENERICO)) {
      OpenWeatherClient c = openWeather(lb.restClient(f));
      rodar("openWeather." + f, lb, c::fetch5DayForecast);
    }
  }

  @Test
  @DisplayName("OpenWeatherClient: 200 com content-type não-JSON")
  void openWeatherTextoHtml() throws Exception {
    try (LoopbackHttp lb = new LoopbackHttp().comBase(GENERICO)) {
      OpenWeatherClient c =
          openWeather(
              lb.restClient(
                  new Resposta(200, Map.of("Content-Type", "text/html"), "<html>oi</html>")));
      rodar("openWeather.TEXTO_HTML", lb, c::fetch5DayForecast);
    }
  }

  @Test
  @DisplayName("OpenWeatherClient: requisição (GET, query, sem Authorization) e tipos do JSON")
  void openWeatherRequisicaoETipos() throws Exception {
    try (LoopbackHttp lb = new LoopbackHttp().comBase(GENERICO)) {
      OpenWeatherClient c =
          openWeather(
              lb.restClient(
                  Resposta.json(
                      200,
                      "{\"cnt\":40,\"cod\":\"200\",\"list\":[{\"dt\":1,\"main\":{\"temp\":22.5,"
                          + "\"humidity\":60},\"weather\":[{\"id\":800,\"description\":\"céu limpo\"}]}],"
                          + "\"city\":{\"name\":\"Santa Luzia\",\"coord\":{\"lat\":-19.77}}}")));

      Map<String, Object> r = c.fetch5DayForecast();

      Requisicao req = lb.servidor().requisicoes().get(0);
      assertThat(req.metodo()).isEqualTo("GET");
      assertThat(req.uri())
          .isEqualTo("/forecast?q=Belo+Horizonte&appid=" + SEGREDO + "&units=metric&lang=pt_br");
      assertThat(req.header("Accept"))
          .isEqualTo("application/json, application/yaml, application/*+json");
      assertThat(req.header("Authorization")).isNull();
      assertThat(r.get("cnt")).isInstanceOf(Integer.class);
      assertThat(r.get("cod")).isEqualTo("200");
      assertThat(r.get("list")).isInstanceOf(List.class);
      Map<?, ?> item = (Map<?, ?>) ((List<?>) r.get("list")).get(0);
      assertThat(((Map<?, ?>) item.get("main")).get("temp")).isInstanceOf(Double.class);
      assertThat(((Map<?, ?>) item.get("main")).get("humidity")).isInstanceOf(Integer.class);
      assertThat(((Map<?, ?>) ((List<?>) item.get("weather")).get(0)).get("description"))
          .isEqualTo("céu limpo");
      assertThat(((Map<?, ?>) r.get("city")).get("name")).isEqualTo("Santa Luzia");
    }
  }

  // ---------------------------------------------------------------- Distance Matrix
  @ParameterizedTest(name = "DistanceMatrix: {0}")
  @EnumSource(Falha.class)
  @DisplayName("DistanceMatrixClient: desfecho por falha")
  void distancePorFalha(Falha f) throws Exception {
    try (LoopbackHttp lb = new LoopbackHttp().comBase(GENERICO)) {
      DistanceMatrixClient c = distance(lb.restClient(f));
      rodar("distance." + f, lb, () -> c.getDistance(1.5, 2.5, 3.5, 4.5));
    }
  }

  @ParameterizedTest(name = "DistanceMatrix 200 com status de erro do Google: {0}")
  @org.junit.jupiter.params.provider.ValueSource(
      strings = {"OVER_QUERY_LIMIT", "REQUEST_DENIED", "INVALID_REQUEST", "NOT_FOUND"})
  @DisplayName("DistanceMatrixClient: erro do Google no corpo de um HTTP 200")
  void distanceStatusNoCorpo(String status) throws Exception {
    try (LoopbackHttp lb = new LoopbackHttp().comBase(GENERICO)) {
      String corpo =
          "NOT_FOUND".equals(status)
              ? "{\"status\":\"OK\",\"rows\":[{\"elements\":[{\"status\":\"NOT_FOUND\"}]}]}"
              : "{\"status\":\"" + status + "\",\"error_message\":\"x\",\"rows\":[]}";
      DistanceMatrixClient c = distance(lb.restClient(Resposta.json(200, corpo)));
      rodar("distance.STATUS_" + status, lb, () -> c.getDistance(1.5, 2.5, 3.5, 4.5));
    }
  }

  @Test
  @DisplayName("DistanceMatrixClient: requisição (GET, query, Accept) e resposta grande")
  void distanceRequisicaoEGrande() throws Exception {
    try (LoopbackHttp lb = new LoopbackHttp().comBase(GENERICO)) {
      String grande = "x".repeat(2_000_000);
      DistanceMatrixClient c =
          distance(
              lb.restClient(
                  Resposta.json(
                      200,
                      "{\"extra\":\""
                          + grande
                          + "\",\"rows\":[{\"elements\":[{\"distance\":{\"text\":\"12,3 km\"},"
                          + "\"duration\":{\"text\":\"25 min\"}}]}]}")));

      var r = c.getDistance(1.5, 2.5, 3.5, 4.5);

      assertThat(r.distance()).isEqualTo("12,3 km");
      assertThat(r.duration()).isEqualTo("25 min");
      Requisicao req = lb.servidor().requisicoes().get(0);
      assertThat(req.metodo()).isEqualTo("GET");
      assertThat(req.caminho()).isEqualTo("/maps/api/distancematrix/json");
      assertThat(req.uri())
          .contains("origins=1.5,2.5")
          .contains("destinations=3.5,4.5")
          .contains("key=" + SEGREDO);
      assertThat(req.header("Authorization")).isNull();
      assertThat(req.header("Accept"))
          .isEqualTo("text/plain, application/json, application/yaml, application/*+json, */*");
    }
  }

  // ---------------------------------------------------------------- UltraMsg
  @ParameterizedTest(name = "UltraMsg sendChat: {0}")
  @EnumSource(Falha.class)
  @DisplayName("UltraMsgClient.sendChat: desfecho por falha")
  void ultraPorFalha(Falha f) throws Exception {
    try (LoopbackHttp lb = new LoopbackHttp().comBase(GENERICO)) {
      UltraMsgClient c = ultra(lb.restClient(f));
      rodar("ultra." + f, lb, () -> c.sendChat("+5531999990000", "oi"));
    }
  }

  @Test
  @DisplayName(
      "UltraMsgClient: 200 com \"error\" no corpo é falha lógica; sucesso envia form correto")
  void ultraCorpoComErroESucesso() throws Exception {
    try (LoopbackHttp lb = new LoopbackHttp().comBase(GENERICO)) {
      UltraMsgClient c =
          ultra(lb.restClient(Resposta.json(200, "{\"error\":\"instancia sem credito\"}")));
      rodar("ultra.ERRO_NO_CORPO_200", lb, () -> c.sendChat("+5531999990000", "oi"));
    }
    try (LoopbackHttp lb = new LoopbackHttp().comBase(GENERICO)) {
      UltraMsgClient c = ultra(lb.restClient(Resposta.json(200, "{\"sent\":\"true\",\"id\":7}")));

      var r = c.sendChat("+5531999990000", "olá mundo");

      assertThat(r.successful()).isTrue();
      Requisicao req = lb.servidor().requisicoes().get(0);
      assertThat(req.metodo()).isEqualTo("POST");
      assertThat(req.uri()).isEqualTo("/instance1/messages/chat?token=TEST_TOKEN_456");
      assertThat(req.header("Content-Type")).startsWith("application/x-www-form-urlencoded");
      assertThat(req.header("Accept"))
          .isEqualTo("text/plain, application/json, application/yaml, application/*+json, */*");
      assertThat(req.corpo()).isEqualTo("to=%2B5531999990000&body=ol%C3%A1+mundo");
    }
  }

  @Test
  @DisplayName("UltraMsgClient.sendDocument: documento grande (2 MB) chega íntegro, em base64")
  void ultraDocumentoGrande() throws Exception {
    try (LoopbackHttp lb = new LoopbackHttp().comBase(GENERICO)) {
      UltraMsgClient c = ultra(lb.restClient(Resposta.json(200, "{\"sent\":\"true\"}")));
      byte[] doc = new byte[2_000_000];
      java.util.Arrays.fill(doc, (byte) 7);

      var r = c.sendDocument("+5531999990000", "legenda", doc, "nota.pdf");

      assertThat(r.successful()).isTrue();
      Requisicao req = lb.servidor().requisicoes().get(0);
      assertThat(req.caminho()).isEqualTo("/instance1/messages/document");
      assertThat(req.corpo()).contains("filename=nota.pdf").contains("caption=legenda");
      assertThat(req.corpo().length()).isGreaterThan(2_600_000);
    }
  }

  // ---------------------------------------------------------------- Gemini
  @ParameterizedTest(name = "Gemini: {0}")
  @EnumSource(Falha.class)
  @DisplayName("GeminiApiClient: desfecho por falha")
  void geminiPorFalha(Falha f) throws Exception {
    try (LoopbackHttp lb = new LoopbackHttp().comBase(GEMINI)) {
      GeminiApiClient c = gemini(lb.restClient(f));
      rodar("gemini." + f, lb, () -> c.generateContent("{\"contents\":[]}"));
    }
  }

  @Test
  @DisplayName(
      "GeminiApiClient: requisição (POST JSON, x-goog-api-key), corpo cru e resposta grande")
  void geminiRequisicaoEResposta() throws Exception {
    try (LoopbackHttp lb = new LoopbackHttp().comBase(GEMINI)) {
      String grande = "y".repeat(3_000_000);
      String resposta = "{\"candidates\":[{\"texto\":\"" + grande + "\"}]}";
      GeminiApiClient c = gemini(lb.restClient(Resposta.json(200, resposta)));

      String corpo = c.generateContent("{\"contents\":[{\"parts\":[]}]}");

      assertThat(corpo).isEqualTo(resposta);
      Requisicao req = lb.servidor().requisicoes().get(0);
      assertThat(req.metodo()).isEqualTo("POST");
      assertThat(req.caminho()).isEqualTo("/v1beta/models/gemini-teste:generateContent");
      assertThat(req.uri()).doesNotContain(SEGREDO);
      assertThat(req.header("x-goog-api-key")).isEqualTo(SEGREDO);
      assertThat(req.header("Content-Type")).startsWith("application/json");
      assertThat(req.header("Accept"))
          .isEqualTo("text/plain, application/json, application/yaml, application/*+json, */*");
      assertThat(req.corpo()).isEqualTo("{\"contents\":[{\"parts\":[]}]}");
      assertThat(c.isConfigured()).isTrue();
    }
  }
}
