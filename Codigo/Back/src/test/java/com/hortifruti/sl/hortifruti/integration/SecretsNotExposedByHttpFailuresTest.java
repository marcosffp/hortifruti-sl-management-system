package com.hortifruti.sl.hortifruti.integration;

import static org.assertj.core.api.Assertions.assertThat;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.IThrowableProxy;
import ch.qos.logback.classic.spi.ThrowableProxyUtil;
import ch.qos.logback.core.read.ListAppender;
import com.hortifruti.sl.hortifruti.config.email.GenericRestClientConfig;
import com.hortifruti.sl.hortifruti.config.maps.MapsRestClientConfig;
import com.hortifruti.sl.hortifruti.exception.DomainException;
import com.hortifruti.sl.hortifruti.exception.GlobalExceptionHandler;
import com.hortifruti.sl.hortifruti.exception.climate.WeatherApiException;
import com.hortifruti.sl.hortifruti.exception.notification.NotificationOutcomeUnknownException;
import com.hortifruti.sl.hortifruti.integration.googlemaps.DistanceMatrixClient;
import com.hortifruti.sl.hortifruti.integration.maps.PlacesClient;
import com.hortifruti.sl.hortifruti.integration.openweather.OpenWeatherClient;
import com.hortifruti.sl.hortifruti.integration.whatsapp.UltraMsgClient;
import com.hortifruti.sl.hortifruti.service.notification.whatsapp.WhatsAppService;
import com.hortifruti.sl.hortifruti.support.RecordingHttpServer;
import com.hortifruti.sl.hortifruti.support.RecordingHttpServer.Resposta;
import java.net.ServerSocket;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpRequest;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.http.client.support.HttpRequestWrapper;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.client.RestClient;

/**
 * Chaves e tokens que viajam na query string (Distance Matrix, UltraMsg, OpenWeather, Places) não
 * podem aparecer em mensagem de exceção, log nem resposta ao usuário — nem quando o provedor falha
 * (400/403/500), recusa a conexão ou estoura o timeout. Usa SOCKETS REAIS (loopback): as
 * requisições levam a URL REAL do provedor (com a query), reescrita só no destino físico, de modo
 * que a mensagem da exceção é a produzida pelo framework de verdade. Valores fictícios; nenhuma
 * chamada externa. O nível de log do ROOT é fixado em INFO (padrão do Spring Boot e do Railway: não
 * há {@code logging.level} nas propriedades nem {@code LOGGING_LEVEL_*} nos serviços).
 */
class SecretsNotExposedByHttpFailuresTest {

  private static final String SEGREDO = "TEST_SECRET_123";
  private static final String TOKEN = "TEST_TOKEN_456";

  enum Falha {
    HTTP_400,
    HTTP_403,
    HTTP_500,
    CONEXAO_RECUSADA,
    READ_TIMEOUT
  }

  private RecordingHttpServer servidor;
  private ListAppender<ILoggingEvent> logs;
  private Logger root;
  private Level nivelOriginal;

  @BeforeEach
  void setUp() throws Exception {
    servidor = RecordingHttpServer.iniciar();
    root = (Logger) LoggerFactory.getLogger(Logger.ROOT_LOGGER_NAME);
    nivelOriginal = root.getLevel();
    root.setLevel(Level.INFO);
    logs = new ListAppender<>();
    logs.start();
    root.addAppender(logs);
  }

  @AfterEach
  void tearDown() {
    root.detachAppender(logs);
    root.setLevel(nivelOriginal);
    servidor.close();
  }

  private static SimpleClientHttpRequestFactory fabrica() {
    SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
    factory.setConnectTimeout(1_000);
    factory.setReadTimeout(300);
    return factory;
  }

  /** RestClient cujas requisições mantêm a URL real mas são entregues ao servidor local. */
  private RestClient restClient(Falha falha) throws Exception {
    return restClient(falha, new GenericRestClientConfig().genericRestClient());
  }

  private RestClient restClientMapas(Falha falha) throws Exception {
    return restClient(falha, new MapsRestClientConfig().mapsRestClient());
  }

  private RestClient restClient(Falha falha, RestClient producao) throws Exception {
    // parte do bean REAL de produção (com seus interceptors); só troca prazos e destino
    return producao.mutate().requestFactory(fabrica()).requestInterceptor(paraLocal(falha)).build();
  }

  private ClientHttpRequestInterceptor paraLocal(Falha falha) throws Exception {
    int porta = servidor.porta();
    switch (falha) {
      case HTTP_400 -> servidor.padrao(r -> Resposta.json(400, "{\"error\":\"bad request\"}"));
      case HTTP_403 -> servidor.padrao(r -> Resposta.json(403, "{\"error\":\"forbidden\"}"));
      case HTTP_500 -> servidor.padrao(r -> Resposta.json(500, "{\"error\":\"boom\"}"));
      case READ_TIMEOUT ->
          servidor.padrao(
              r -> {
                try {
                  Thread.sleep(1_500);
                } catch (InterruptedException e) {
                  Thread.currentThread().interrupt();
                }
                return Resposta.json(200, "{}");
              });
      case CONEXAO_RECUSADA -> {
        try (ServerSocket s = new ServerSocket(0)) {
          porta = s.getLocalPort(); // fechada ao sair do bloco
        }
      }
    }
    final int destino = porta;
    return (HttpRequest request,
        byte[] body,
        org.springframework.http.client.ClientHttpRequestExecution exec) ->
        exec.execute(
            new HttpRequestWrapper(request) {
              @Override
              public URI getURI() {
                URI u = super.getURI();
                String q = u.getRawQuery() == null ? "" : "?" + u.getRawQuery();
                return URI.create("http://localhost:" + destino + u.getRawPath() + q);
              }
            },
            body);
  }

  private static Throwable falhaDe(Callable<?> chamada) {
    try {
      chamada.call();
    } catch (Throwable t) {
      return t;
    }
    throw new AssertionError("a chamada deveria ter falhado");
  }

  private static List<String> mensagensDaCadeia(Throwable t) {
    List<String> out = new ArrayList<>();
    for (Throwable c = t; c != null && out.size() < 20; c = c.getCause()) {
      out.add(String.valueOf(c.getMessage()));
    }
    return out;
  }

  private String tudoQueFoiLogado() {
    StringBuilder sb = new StringBuilder();
    for (ILoggingEvent e : logs.list) {
      sb.append(e.getFormattedMessage()).append('\n');
      IThrowableProxy p = e.getThrowableProxy();
      if (p != null) {
        sb.append(ThrowableProxyUtil.asString(p)).append('\n');
      }
    }
    return sb.toString();
  }

  private void assertSemSegredo(Throwable falha, Object respostaAoUsuario, String... segredos) {
    for (String segredo : segredos) {
      assertThat(mensagensDaCadeia(falha)).noneMatch(m -> m.contains(segredo));
      assertThat(tudoQueFoiLogado()).doesNotContain(segredo);
      if (respostaAoUsuario != null) {
        assertThat(respostaAoUsuario.toString()).doesNotContain(segredo);
      }
    }
  }

  private static MockHttpServletRequest requisicao() {
    return new MockHttpServletRequest("GET", "/api/teste");
  }

  @ParameterizedTest(name = "Distance Matrix: {0}")
  @EnumSource(Falha.class)
  @DisplayName("Distance Matrix: a chave não vai à exceção, aos logs nem à resposta do handler")
  void distanceMatrix(Falha falha) throws Exception {
    DistanceMatrixClient client = new DistanceMatrixClient(restClient(falha));
    ReflectionTestUtils.setField(client, "apiKey", SEGREDO);

    Throwable erro = falhaDe(() -> client.getDistance(1.5, 2.5, 3.5, 4.5));
    var resposta =
        new GlobalExceptionHandler().handleGenericException((Exception) erro, requisicao());

    if (falha != Falha.CONEXAO_RECUSADA) {
      // prova de sanidade: a chave de fato viajou na URL real da requisição
      assertThat(servidor.requisicoes()).isNotEmpty();
      assertThat(servidor.requisicoes().get(0).uri()).contains("key=" + SEGREDO);
    }
    assertSemSegredo(erro, resposta, SEGREDO);
  }

  @ParameterizedTest(name = "UltraMsg: {0}")
  @EnumSource(Falha.class)
  @DisplayName("UltraMsg: o token não vai à exceção, aos logs nem à resposta ao usuário")
  void ultraMsg(Falha falha) throws Exception {
    UltraMsgClient client = new UltraMsgClient(restClient(falha));
    ReflectionTestUtils.setField(client, "ultraMsgToken", TOKEN);
    ReflectionTestUtils.setField(client, "instanceId", "instance1");
    ReflectionTestUtils.setField(client, "baseUrl", "https://api.ultramsg.test/");
    WhatsAppService service = new WhatsAppService(client);

    Throwable erro = falhaDe(() -> service.sendTextMessage("31999990000", "oi"));
    assertThat(erro).isInstanceOf(NotificationOutcomeUnknownException.class);
    var resposta =
        new GlobalExceptionHandler().handleDomainException((DomainException) erro, requisicao());

    assertSemSegredo(erro, resposta, TOKEN);
    assertThat(((DomainException) erro).getMessage()).contains("31999990000");
  }

  @ParameterizedTest(name = "OpenWeather: {0}")
  @EnumSource(Falha.class)
  @DisplayName("OpenWeather: a chave (appid) não vai à exceção, aos logs nem à resposta do handler")
  void openWeather(Falha falha) throws Exception {
    OpenWeatherClient client = new OpenWeatherClient(restClient(falha));
    ReflectionTestUtils.setField(client, "apiKey", SEGREDO);
    ReflectionTestUtils.setField(client, "city", "Belo Horizonte");
    ReflectionTestUtils.setField(client, "units", "metric");
    ReflectionTestUtils.setField(client, "lang", "pt_br");
    ReflectionTestUtils.setField(client, "forecastUrl", "https://weather.test/forecast");

    Throwable erro = falhaDe(client::fetch5DayForecast);
    assertThat(erro).isInstanceOf(WeatherApiException.class);
    var resposta =
        new GlobalExceptionHandler()
            .handleWeatherApiException((WeatherApiException) erro, requisicao());

    assertSemSegredo(erro, resposta, SEGREDO);
  }

  @ParameterizedTest(name = "Places: {0}")
  @EnumSource(Falha.class)
  @DisplayName("Places: a chave não vai à exceção, aos logs nem à resposta do handler")
  void places(Falha falha) throws Exception {
    PlacesClient client = new PlacesClient(restClientMapas(falha), "", SEGREDO);

    Throwable erro = falhaDe(() -> client.autocomplete("rua das flores"));
    var resposta =
        new GlobalExceptionHandler().handleDomainException((DomainException) erro, requisicao());

    assertSemSegredo(erro, resposta, SEGREDO);
  }

  @Test
  @DisplayName("Places: 'error_message' do Google com key=... é redigido antes de ir ao log")
  void placesErrorMessageComChaveERedigido() throws Exception {
    PlacesClient client = new PlacesClient(restClientMapas(Falha.HTTP_400), "", SEGREDO);
    servidor.padrao(
        r ->
            Resposta.json(
                200,
                "{\"status\":\"REQUEST_DENIED\",\"error_message\":\"API key not valid: key="
                    + SEGREDO
                    + "\"}"));

    Throwable erro = falhaDe(() -> client.autocomplete("rua das flores"));
    var resposta =
        new GlobalExceptionHandler().handleDomainException((DomainException) erro, requisicao());

    assertSemSegredo(erro, resposta, SEGREDO);
    assertThat(tudoQueFoiLogado()).contains("REQUEST_DENIED").contains("key=[redigido]");
  }

  @Test
  @DisplayName(
      "Informativo: com DEBUG ligado no framework o cliente HTTP do Spring loga a URL COMPLETA (com a chave);"
          + " por isso LOGGING_LEVEL_* de DEBUG nunca deve ser ligado em produção")
  void comDebugOFrameworkLogaAUrl() throws Exception {
    Logger web = (Logger) LoggerFactory.getLogger("org.springframework.web.client");
    Level antes = web.getLevel();
    web.setLevel(Level.DEBUG);
    try {
      servidor.padrao(r -> Resposta.json(200, "{\"rows\":[]}"));
      DistanceMatrixClient client = new DistanceMatrixClient(restClient(Falha.HTTP_400));
      ReflectionTestUtils.setField(client, "apiKey", SEGREDO);
      servidor.padrao(r -> Resposta.json(200, "{\"rows\":[]}"));
      falhaDe(() -> client.getDistance(1.5, 2.5, 3.5, 4.5));
    } finally {
      web.setLevel(antes);
    }
    System.out.println(
        "[secrets] DEBUG no framework expõe a chave no log: "
            + tudoQueFoiLogado().contains(SEGREDO));
  }
}
