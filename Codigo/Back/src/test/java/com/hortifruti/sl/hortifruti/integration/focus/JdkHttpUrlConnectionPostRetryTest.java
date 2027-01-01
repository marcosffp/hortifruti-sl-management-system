package com.hortifruti.sl.hortifruti.integration.focus;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

/**
 * Investigação (servidor TCP local, nenhuma chamada externa): o transporte do {@code
 * focusNfeRestClient} é {@link SimpleClientHttpRequestFactory}, isto é, {@code HttpURLConnection}
 * do JDK. Esse transporte tem política PRÓPRIA de reenvio, independente do {@code
 * executeWithNetworkRetry} da aplicação: quando uma conexão keep-alive reaproveitada falha antes de
 * qualquer resposta, o JDK reabre a conexão e reenvia a requisição — a menos que seja POST em modo
 * streaming ou com {@code sun.net.http.retryPost=false}.
 *
 * <p>O {@code SimpleClientHttpRequest} do Spring 7.1.1 SEMPRE escreve o corpo em streaming ({@code
 * setFixedLengthStreamingMode} ou {@code setChunkedStreamingMode}; não há opção de buffer), então o
 * corpo não é reproduzível e o JDK não reenvia o POST. O GET de controle prova que o teste detecta
 * um reenvio do JDK. A contagem é feita no SERVIDOR (requisições recebidas), não no cliente.
 */
class JdkHttpUrlConnectionPostRetryTest {

  private static final String BODY = "{\"ref\":\"abc\"}";

  /** Servidor bruto: cada conexão aceita uma lista de "comportamentos" por requisição. */
  private static final class RawServer implements AutoCloseable {
    enum Acao {
      RESPONDER_200_KEEP_ALIVE,
      LER_E_FECHAR_SEM_RESPOSTA,
      LER_E_NAO_RESPONDER
    }

    private final ServerSocket socket;
    private final List<String> postsRecebidos = new CopyOnWriteArrayList<>();
    private final AtomicInteger conexoes = new AtomicInteger();
    private final List<Acao> roteiro;
    private final AtomicInteger indice = new AtomicInteger();
    private volatile boolean ativo = true;

    RawServer(Acao... roteiro) throws IOException {
      this.socket = new ServerSocket(0, 50, InetAddress.getLoopbackAddress());
      this.roteiro = List.of(roteiro);
      Thread t = new Thread(this::aceitar, "raw-server");
      t.setDaemon(true);
      t.start();
    }

    int porta() {
      return socket.getLocalPort();
    }

    int posts() {
      return postsRecebidos.size();
    }

    int conexoes() {
      return conexoes.get();
    }

    private void aceitar() {
      while (ativo) {
        try {
          Socket c = socket.accept();
          conexoes.incrementAndGet();
          Thread t = new Thread(() -> atender(c));
          t.setDaemon(true);
          t.start();
        } catch (IOException e) {
          return;
        }
      }
    }

    private void atender(Socket c) {
      try (c) {
        InputStream in = c.getInputStream();
        OutputStream out = c.getOutputStream();
        while (true) {
          String requisicao = lerRequisicao(in);
          if (requisicao == null) {
            return;
          }
          postsRecebidos.add(requisicao);
          int i = indice.getAndIncrement();
          Acao acao = i < roteiro.size() ? roteiro.get(i) : Acao.RESPONDER_200_KEEP_ALIVE;
          switch (acao) {
            case RESPONDER_200_KEEP_ALIVE -> {
              out.write(
                  ("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: 2\r\n\r\n{}")
                      .getBytes(StandardCharsets.UTF_8));
              out.flush();
            }
            case LER_E_FECHAR_SEM_RESPOSTA -> {
              return; // fecha o socket (try-with-resources) sem enviar nada
            }
            case LER_E_NAO_RESPONDER -> {
              Thread.sleep(5_000);
              return;
            }
          }
        }
      } catch (Exception e) {
        // conexão encerrada pelo cliente
      }
    }

    private static String lerRequisicao(InputStream in) throws IOException {
      ByteArrayOutputStream cab = new ByteArrayOutputStream();
      int b;
      int[] fim = {0};
      while ((b = in.read()) != -1) {
        cab.write(b);
        fim[0] = (b == '\r' || b == '\n') ? fim[0] + 1 : 0;
        if (fim[0] == 4) {
          break;
        }
      }
      if (cab.size() == 0) {
        return null;
      }
      String cabecalho = cab.toString(StandardCharsets.UTF_8);
      int tamanho = 0;
      for (String linha : cabecalho.split("\r\n")) {
        if (linha.toLowerCase().startsWith("content-length:")) {
          tamanho = Integer.parseInt(linha.substring(15).trim());
        }
      }
      byte[] corpo = in.readNBytes(tamanho);
      return cabecalho.split("\r\n")[0] + " | " + new String(corpo, StandardCharsets.UTF_8);
    }

    @Override
    public void close() throws IOException {
      ativo = false;
      socket.close();
    }
  }

  private RestClient rest;

  @BeforeEach
  void setUp() {
    SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
    factory.setConnectTimeout(1_000);
    factory.setReadTimeout(1_000);
    // bean REAL de produção do Focus (com EagerStatusInterceptor); só troca a fábrica
    rest =
        new FocusNfeRestClientConfig()
            .focusNfeRestClient()
            .mutate()
            .requestFactory(factory)
            .build();
  }

  @AfterEach
  void tearDown() {
    // HttpURLConnection mantém conexões keep-alive em cache global: cada teste usa porta própria.
  }

  private void post(int porta) {
    HttpHeaders h = new HttpHeaders();
    h.setContentType(MediaType.APPLICATION_JSON);
    rest.post()
        .uri("http://localhost:" + porta + "/v2/nfe?ref=abc")
        .headers(x -> x.addAll(h))
        .body(BODY)
        .retrieve()
        .toBodilessEntity();
  }

  @Test
  @DisplayName("Servidor sem falha: um POST, uma conexão")
  void semFalha() throws Exception {
    try (RawServer s = new RawServer()) {
      post(s.porta());
      assertThat(s.posts()).isEqualTo(1);
      assertThat(s.conexoes()).isEqualTo(1);
    }
  }

  @Test
  @DisplayName("Conexão NOVA que cai sem resposta: o JDK não reenvia o POST (1 POST recebido)")
  void conexaoNovaQueCai() throws Exception {
    try (RawServer s = new RawServer(RawServer.Acao.LER_E_FECHAR_SEM_RESPOSTA)) {
      assertThatThrownBy(() -> post(s.porta())).isInstanceOf(ResourceAccessException.class);
      assertThat(s.posts()).isEqualTo(1);
    }
  }

  @Test
  @DisplayName("Read timeout em conexão nova: o JDK não reenvia o POST (1 POST recebido)")
  void readTimeoutConexaoNova() throws Exception {
    try (RawServer s = new RawServer(RawServer.Acao.LER_E_NAO_RESPONDER)) {
      assertThatThrownBy(() -> post(s.porta()))
          .isInstanceOf(ResourceAccessException.class)
          .hasRootCauseInstanceOf(java.net.SocketTimeoutException.class);
      assertThat(s.posts()).isEqualTo(1);
    }
  }

  private void get(int porta) {
    rest.get().uri("http://localhost:" + porta + "/v2/nfe/abc").retrieve().toBodilessEntity();
  }

  private static final RawServer.Acao[] CONEXAO_REAPROVEITADA_CAI = {
    RawServer.Acao.RESPONDER_200_KEEP_ALIVE, RawServer.Acao.LER_E_FECHAR_SEM_RESPOSTA
  };

  @Test
  @DisplayName(
      "Conexão keep-alive reaproveitada que cai sem resposta: o JDK NÃO reenvia o POST (2 POSTs"
          + " recebidos, os 2 enviados pela aplicação)")
  void conexaoReaproveitadaQueCaiNaoReenviaPost() throws Exception {
    try (RawServer s = new RawServer(CONEXAO_REAPROVEITADA_CAI)) {
      post(s.porta()); // abre a conexão e a deixa no cache keep-alive
      assertThatThrownBy(() -> post(s.porta())) // reaproveita; o servidor fecha sem responder
          .isInstanceOf(ResourceAccessException.class);
      assertThat(s.posts()).isEqualTo(2);
      assertThat(s.conexoes()).isEqualTo(1);
    }
  }

  @Test
  @DisplayName(
      "Controle: no mesmo cenário o JDK REENVIA o GET por conta própria (o teste detecta reenvio)")
  void controleGetEReenviadoPeloJdk() throws Exception {
    try (RawServer s = new RawServer(CONEXAO_REAPROVEITADA_CAI)) {
      get(s.porta());
      get(s.porta()); // o JDK reabre a conexão e reenvia: o 2º GET dá certo sem exceção
      assertThat(s.posts()).isEqualTo(3); // (contador de requisições) 1 + 1 + reenvio do JDK
      assertThat(s.conexoes()).isEqualTo(2);
    }
  }
}
