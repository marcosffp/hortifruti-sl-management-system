package com.hortifruti.sl.hortifruti.support;

import com.hortifruti.sl.hortifruti.support.RecordingHttpServer.Requisicao;
import com.hortifruti.sl.hortifruti.support.RecordingHttpServer.Resposta;
import java.net.ServerSocket;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
import org.apache.hc.client5.http.HttpRequestRetryStrategy;
import org.apache.hc.client5.http.config.ConnectionConfig;
import org.apache.hc.client5.http.config.RequestConfig;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.client5.http.impl.classic.HttpClients;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManagerBuilder;
import org.apache.hc.core5.util.Timeout;
import org.springframework.http.HttpRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.ClientHttpRequestExecution;
import org.springframework.http.client.ClientHttpRequestFactory;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import org.springframework.http.client.HttpComponentsClientHttpRequestFactory;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.http.client.support.HttpRequestWrapper;
import org.springframework.web.client.RestClient;

/**
 * Suporte da B0: um {@link RestClient} cujas requisições mantêm a URL REAL do provedor (host,
 * caminho e query — é a que aparece nas mensagens de exceção) mas são entregues, por SOCKET REAL, a
 * um {@link RecordingHttpServer} em loopback. {@link #tentativas()} conta o que o CLIENTE
 * despachou; {@link #aguardarServidor(int)} espera o servidor registrar tudo (handlers lentos são
 * serializados pelo servidor), de modo que a contagem no servidor seja determinística.
 *
 * <p>É {@link AutoCloseable}: fecha o servidor e os clientes Apache que criou (o pool de conexões
 * deles não fica aberto depois do teste).
 *
 * <p>Prazos: os cenários normais usam um timeout folgado (5 s) para não depender da velocidade da
 * máquina; só o cenário {@link Falha#READ_TIMEOUT} usa o prazo curto, e o servidor demora mais que
 * ele para provocá-lo.
 */
public final class LoopbackHttp implements AutoCloseable {

  /** Situações de falha/resposta comuns às integrações. */
  public enum Falha {
    SEM_CONTEUDO_204,
    VAZIO_200,
    JSON_INVALIDO_200,
    HTTP_401,
    HTTP_403,
    HTTP_404,
    HTTP_429,
    HTTP_500,
    HTTP_503,
    CONEXAO_RECUSADA,
    READ_TIMEOUT
  }

  /** Timeout de leitura do cenário {@link Falha#READ_TIMEOUT} (HttpURLConnection). */
  public static final int READ_TIMEOUT_MS = 150;

  private static final int ATRASO_DO_SERVIDOR_MS = 400;

  /** Timeout de leitura dos cenários que NÃO são de timeout. */
  private static final int TIMEOUT_NORMAL_MS = 5_000;

  /**
   * No transporte Apache o timeout de resposta do cenário de timeout precisa ser MAIOR que o
   * intervalo de retry padrão (1 s): a biblioteca não repete se esperar mais que o timeout. Com 150
   * ms o retry de 429/503 ficaria mascarado.
   */
  private static final int APACHE_TIMEOUT_DE_RESPOSTA_MS = 1_500;

  private static final int APACHE_ATRASO_DO_SERVIDOR_MS = 2_500;

  private final RecordingHttpServer servidor;
  private final boolean apache;
  private final AtomicInteger tentativas = new AtomicInteger();
  private final List<CloseableHttpClient> clientesApache = new ArrayList<>();
  private RestClient base = RestClient.create();
  private HttpRequestRetryStrategy retryStrategy;

  public LoopbackHttp() throws Exception {
    this(false);
  }

  /**
   * {@code apache = true}: transporte Apache HttpClient 5 (como BB/Sicoob em produção, com a
   * estratégia de retry PADRÃO da biblioteca, salvo {@link #comEstrategiaDeRetry}), em vez de
   * {@code HttpURLConnection}.
   */
  public LoopbackHttp(boolean apache) throws Exception {
    this.servidor = RecordingHttpServer.iniciar();
    this.apache = apache;
  }

  public RecordingHttpServer servidor() {
    return servidor;
  }

  /** Usa a política de retry do Apache de produção do cliente que se quer exercitar. */
  public LoopbackHttp comEstrategiaDeRetry(HttpRequestRetryStrategy estrategia) {
    this.retryStrategy = estrategia;
    return this;
  }

  /**
   * Parte do {@code RestClient} de PRODUÇÃO (mesmos interceptors da configuração) e só troca a
   * fábrica pela de teste (prazos curtos) e acrescenta o redirecionador para o servidor local;
   * assim o comportamento exercitado é o do bean real. Sem isto, usa um cliente "nu".
   */
  public LoopbackHttp comBase(RestClient producao) {
    this.base = producao;
    return this;
  }

  /** Servidor com a resposta de uma {@link Falha}; devolve o cliente HTTP correspondente. */
  public RestClient restClient(Falha falha) throws Exception {
    int porta = configurar(falha);
    return restClientPara(porta, falha == Falha.READ_TIMEOUT);
  }

  /** Servidor respondendo {@code resposta} a toda requisição. */
  public RestClient restClient(Resposta resposta) throws Exception {
    servidor.padrao(r -> resposta);
    return restClientPara(servidor.porta(), false);
  }

  /** Servidor com função de resposta própria. */
  public RestClient restClient(Function<Requisicao, Resposta> funcao) throws Exception {
    servidor.padrao(funcao);
    return restClientPara(servidor.porta(), false);
  }

  /** Cliente de produção ({@code base}) entregue a um servidor local qualquer, sem contagem. */
  public static RestClient restClientParaPorta(int porta, RestClient base) {
    return base.mutate()
        .requestFactory(fabricaSimples(TIMEOUT_NORMAL_MS))
        .requestInterceptor(paraLocal(porta, null))
        .build();
  }

  /** Interceptor que entrega a requisição a {@code localhost:porta} mantendo caminho e query. */
  public static ClientHttpRequestInterceptor paraLocal(int porta, AtomicInteger contador) {
    return (HttpRequest request, byte[] body, ClientHttpRequestExecution execution) -> {
      if (contador != null) {
        contador.incrementAndGet();
      }
      return execution.execute(
          new HttpRequestWrapper(request) {
            @Override
            public URI getURI() {
              URI u = super.getURI();
              String q = u.getRawQuery() == null ? "" : "?" + u.getRawQuery();
              return URI.create("http://localhost:" + porta + u.getRawPath() + q);
            }
          },
          body);
    };
  }

  public static int portaFechada() throws Exception {
    try (ServerSocket s = new ServerSocket(0)) {
      return s.getLocalPort();
    }
  }

  /** Requisições que o cliente despachou (inclui as que falharam na conexão). */
  public int tentativas() {
    return tentativas.get();
  }

  /** Espera o servidor registrar as {@code esperadas} requisições (limite de 5 s). */
  public int aguardarServidor(int esperadas) throws InterruptedException {
    long limite = System.nanoTime() + 5_000_000_000L;
    while (servidor.requisicoes().size() < esperadas && System.nanoTime() < limite) {
      Thread.sleep(10);
    }
    return servidor.requisicoes().size();
  }

  /**
   * Executa a chamada e resume o desfecho em texto estável: {@code OK: valor} ou {@code Classe:
   * mensagem [Causa>Causa]}, com a porta de loopback mascarada.
   */
  public static String desfecho(Callable<?> chamada) {
    try {
      Object v = chamada.call();
      return "OK: " + descrever(v);
    } catch (Throwable t) {
      StringBuilder causas = new StringBuilder();
      for (Throwable c = t.getCause(); c != null && causas.length() < 400; c = c.getCause()) {
        causas.append(causas.length() == 0 ? "" : ">").append(c.getClass().getSimpleName());
      }
      return t.getClass().getSimpleName()
          + ": "
          + String.valueOf(t.getMessage()).replaceAll("localhost:\\d+", "localhost:PORTA")
          + (causas.length() == 0 ? "" : " [" + causas + "]");
    }
  }

  @Override
  public void close() {
    servidor.close();
    for (CloseableHttpClient cliente : clientesApache) {
      try {
        cliente.close(); // fecha também o gerenciador de conexões que ele possui
      } catch (java.io.IOException ignorada) {
        // melhor esforço: o teste já terminou
      }
    }
    clientesApache.clear();
  }

  // ------------------------------------------------------------------------------- internos

  private int configurar(Falha falha) throws Exception {
    int porta = servidor.porta();
    switch (falha) {
      case SEM_CONTEUDO_204 -> servidor.padrao(r -> Resposta.status(204));
      case VAZIO_200 -> servidor.padrao(r -> Resposta.json(200, ""));
      case JSON_INVALIDO_200 -> servidor.padrao(r -> Resposta.json(200, "{nao e json"));
      case HTTP_401 -> servidor.padrao(r -> erro(401));
      case HTTP_403 -> servidor.padrao(r -> erro(403));
      case HTTP_404 -> servidor.padrao(r -> erro(404));
      case HTTP_429 -> servidor.padrao(r -> erro(429));
      case HTTP_500 -> servidor.padrao(r -> erro(500));
      case HTTP_503 -> servidor.padrao(r -> erro(503));
      case READ_TIMEOUT ->
          servidor.padrao(
              r -> {
                dormir(apache ? APACHE_ATRASO_DO_SERVIDOR_MS : ATRASO_DO_SERVIDOR_MS);
                return Resposta.json(200, "{}");
              });
      case CONEXAO_RECUSADA -> porta = portaFechada();
    }
    return porta;
  }

  private static Resposta erro(int status) {
    return Resposta.json(status, "{\"mensagem\":\"erro simulado\"}");
  }

  private static void dormir(int ms) {
    try {
      Thread.sleep(ms);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }

  private RestClient restClientPara(int porta, boolean cenarioDeTimeout) {
    return base.mutate()
        .requestFactory(fabrica(cenarioDeTimeout))
        .requestInterceptor(paraLocal(porta, tentativas))
        .build();
  }

  private ClientHttpRequestFactory fabrica(boolean cenarioDeTimeout) {
    if (!apache) {
      return fabricaSimples(cenarioDeTimeout ? READ_TIMEOUT_MS : TIMEOUT_NORMAL_MS);
    }
    var conexoes =
        PoolingHttpClientConnectionManagerBuilder.create()
            .setDefaultConnectionConfig(
                ConnectionConfig.custom().setConnectTimeout(Timeout.ofSeconds(1)).build())
            .build();
    var construtor = HttpClients.custom();
    if (retryStrategy != null) {
      construtor.setRetryStrategy(retryStrategy);
    }
    CloseableHttpClient cliente =
        construtor
            .setConnectionManager(conexoes)
            .setDefaultRequestConfig(
                RequestConfig.custom()
                    .setResponseTimeout(
                        Timeout.ofMilliseconds(
                            cenarioDeTimeout ? APACHE_TIMEOUT_DE_RESPOSTA_MS : TIMEOUT_NORMAL_MS))
                    .build())
            .build();
    clientesApache.add(cliente);
    return new HttpComponentsClientHttpRequestFactory(cliente);
  }

  private static SimpleClientHttpRequestFactory fabricaSimples(int readTimeoutMs) {
    SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
    factory.setConnectTimeout(1_000);
    factory.setReadTimeout(readTimeoutMs);
    return factory;
  }

  private static String descrever(Object v) {
    if (v instanceof byte[] b) {
      return "byte[" + b.length + "]";
    }
    if (v instanceof ResponseEntity<?> r) {
      // sem os headers: carregam Date e outros valores que mudam a cada execução
      return "ResponseEntity[" + r.getStatusCode() + ", body=" + r.getBody() + "]";
    }
    return String.valueOf(v);
  }
}
