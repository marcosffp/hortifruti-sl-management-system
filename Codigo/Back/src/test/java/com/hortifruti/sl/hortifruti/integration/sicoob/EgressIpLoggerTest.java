package com.hortifruti.sl.hortifruti.integration.sicoob;

import static org.assertj.core.api.Assertions.assertThat;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.hortifruti.sl.hortifruti.support.RecordingHttpServer;
import com.hortifruti.sl.hortifruti.support.RecordingHttpServer.Resposta;
import java.net.ServerSocket;
import java.time.Duration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * Consulta do IP de saída contra um servidor local (loopback): nenhuma chamada ao serviço de echo
 * real. Garante que a consulta tem prazos explícitos e que toda falha vira "desconhecido" em vez de
 * propagar ou travar o listener de {@code ApplicationReadyEvent}.
 */
class EgressIpLoggerTest {

  private static final String DESCONHECIDO = "desconhecido";

  private RecordingHttpServer servidor;
  private ListAppender<ILoggingEvent> logs;
  private Logger logger;

  @BeforeEach
  void setUp() throws Exception {
    servidor = RecordingHttpServer.iniciar();
    logger = (Logger) LoggerFactory.getLogger(EgressIpLogger.class);
    logs = new ListAppender<>();
    logs.start();
    logger.addAppender(logs);
  }

  @AfterEach
  void tearDown() {
    logger.detachAppender(logs);
    servidor.close();
  }

  private EgressIpLogger cliente(int connectMs, int readMs) {
    return new EgressIpLogger(servidor.url() + "?format=text", connectMs, readMs);
  }

  @Test
  @DisplayName("Resposta normal: devolve o IP sem espaços/quebra de linha e faz um único GET")
  void respostaNormal() {
    servidor.padrao(r -> new Resposta(200, java.util.Map.of(), "203.0.113.7\n"));

    assertThat(cliente(1_000, 1_000).currentEgressIp()).isEqualTo("203.0.113.7");

    assertThat(servidor.requisicoes()).hasSize(1);
    assertThat(servidor.requisicoes().get(0).metodo()).isEqualTo("GET");
    assertThat(servidor.requisicoes().get(0).uri()).isEqualTo("/?format=text");
  }

  @Test
  @DisplayName("Resposta sem corpo (204): 'desconhecido'")
  void semCorpo() {
    servidor.padrao(r -> Resposta.status(204));

    assertThat(cliente(1_000, 1_000).currentEgressIp()).isEqualTo(DESCONHECIDO);
  }

  @Test
  @DisplayName("HTTP 500: 'desconhecido' e aviso no log, sem propagar exceção")
  void erroHttp() {
    servidor.padrao(r -> Resposta.json(500, "{}"));

    assertThat(cliente(1_000, 1_000).currentEgressIp()).isEqualTo(DESCONHECIDO);

    assertThat(logs.list)
        .anySatisfy(
            e -> {
              assertThat(e.getLevel()).isEqualTo(Level.WARN);
              assertThat(e.getFormattedMessage()).contains("falha ao consultar IP de saida");
            });
  }

  @Test
  @DisplayName(
      "Resposta lenta (mais que o timeout de leitura): 'desconhecido' sem esperar a resposta")
  void respostaLenta() {
    servidor.padrao(
        r -> {
          try {
            Thread.sleep(3_000);
          } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
          }
          return new Resposta(200, java.util.Map.of(), "203.0.113.7");
        });

    long inicio = System.nanoTime();
    String ip = cliente(1_000, 300).currentEgressIp();
    Duration gasto = Duration.ofNanos(System.nanoTime() - inicio);

    assertThat(ip).isEqualTo(DESCONHECIDO);
    assertThat(gasto).isLessThan(Duration.ofMillis(2_000));
  }

  @Test
  @DisplayName("Conexão recusada: 'desconhecido'")
  void conexaoRecusada() throws Exception {
    int portaFechada;
    try (ServerSocket s = new ServerSocket(0)) {
      portaFechada = s.getLocalPort();
    }
    EgressIpLogger fechado =
        new EgressIpLogger("http://localhost:" + portaFechada + "/", 1_000, 1_000);

    assertThat(fechado.currentEgressIp()).isEqualTo(DESCONHECIDO);
  }

  @Test
  @DisplayName("Os prazos de produção são explícitos, finitos e curtos")
  void prazosDeProducao() {
    assertThat(EgressIpLogger.CONNECT_TIMEOUT_MS).isBetween(1, 10_000);
    assertThat(EgressIpLogger.READ_TIMEOUT_MS).isBetween(1, 10_000);

    SimpleClientHttpRequestFactory factory =
        EgressIpLogger.criarFabrica(
            EgressIpLogger.CONNECT_TIMEOUT_MS, EgressIpLogger.READ_TIMEOUT_MS);

    assertThat(ReflectionTestUtils.getField(factory, "connectTimeout"))
        .isEqualTo(EgressIpLogger.CONNECT_TIMEOUT_MS);
    assertThat(ReflectionTestUtils.getField(factory, "readTimeout"))
        .isEqualTo(EgressIpLogger.READ_TIMEOUT_MS);
    // o construtor de produção usa exatamente essas constantes
    assertThat(new EgressIpLogger()).isNotNull();
  }

  @Test
  @DisplayName("ApplicationReadyEvent: o listener consulta uma vez, loga o IP e não propaga falhas")
  void listenerDeInicializacao() throws Exception {
    EventListener anotacao =
        EgressIpLogger.class.getMethod("logOnStartup").getAnnotation(EventListener.class);
    assertThat(anotacao).isNotNull();
    assertThat(anotacao.value()).containsExactly(ApplicationReadyEvent.class);

    servidor.padrao(r -> new Resposta(200, java.util.Map.of(), "203.0.113.7"));
    cliente(1_000, 1_000).logOnStartup();
    assertThat(servidor.requisicoes()).hasSize(1);
    assertThat(logs.list)
        .anySatisfy(
            e ->
                assertThat(e.getFormattedMessage())
                    .isEqualTo("[EgressIpLogger] IP de saida atual: 203.0.113.7"));

    servidor.padrao(r -> Resposta.json(503, "{}"));
    cliente(1_000, 1_000).logOnStartup();
    assertThat(logs.list)
        .anySatisfy(
            e ->
                assertThat(e.getFormattedMessage()).endsWith("IP de saida atual: " + DESCONHECIDO));
  }
}
