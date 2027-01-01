package com.hortifruti.sl.hortifruti.config.ssl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.hortifruti.sl.hortifruti.config.Base64FileDecoder;
import com.hortifruti.sl.hortifruti.integration.bb.BBExtratoClient;
import com.hortifruti.sl.hortifruti.integration.bb.BBSSLConfig;
import com.hortifruti.sl.hortifruti.integration.bb.BBToken;
import com.hortifruti.sl.hortifruti.integration.sicoob.BilletHttpClient;
import com.hortifruti.sl.hortifruti.integration.sicoob.BilletSSLConfig;
import com.hortifruti.sl.hortifruti.integration.sicoob.EgressIpLogger;
import com.hortifruti.sl.hortifruti.integration.sicoob.SicoobExtratoClient;
import com.hortifruti.sl.hortifruti.integration.sicoob.SicoobToken;
import com.hortifruti.sl.hortifruti.support.TestPki;
import java.io.ByteArrayOutputStream;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLServerSocket;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.TrustManagerFactory;
import org.apache.hc.core5.http.message.BasicHeader;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

/**
 * Caracteriza o cliente mTLS ({@link MtlsRestClientFactory}, usado por {@code BBSSLConfig} e {@code
 * BilletSSLConfig}) contra um servidor HTTPS LOCAL que EXIGE certificado de cliente, com PKI
 * FICTÍCIA gerada na hora ({@link TestPki}); nenhum certificado real é usado. É a rede de segurança
 * para trocar a versão do Apache HttpClient 5, cujo pool, TLS e retry sustentam as integrações com
 * BB e Sicoob.
 *
 * <p>Cobre: handshake mTLS com TLS 1.2 e 1.3, certificado de cliente não confiável/expirado,
 * servidor não confiável, PFX ausente e senha errada, headers padrão, reutilização e expiração de
 * conexões do pool, retry de I/O (GET repete, POST não) e proxy HTTP com túnel CONNECT e
 * autenticação. O timeout de 30 s fica num teste opt-in ({@code -Dmtls.slow=true}).
 *
 * <p>O servidor é um {@code SSLServerSocket} mínimo (e não o {@code HttpsServer} do JDK, que fecha
 * a conexão a cada resposta e impediria provar o reaproveitamento do pool). Ele também registra as
 * falhas de handshake VISTAS PELO SERVIDOR, o que prova por que um certificado foi recusado.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class MtlsRestClientFactoryCharacterizationTest {

  private static final String SENHA = TestPki.SENHA;

  /** Requisição vista pelo servidor, com o que foi negociado no TLS. */
  record Visto(
      String metodo,
      String caminho,
      Map<String, String> headers,
      String corpo,
      String protocolo,
      String cnCliente,
      int portaRemota,
      long nanos) {}

  /** O que o servidor faz com uma requisição. */
  record Acao(int status, boolean derrubar, long atrasoMs, String cabecalho) {
    Acao(int status, boolean derrubar, long atrasoMs) {
      this(status, derrubar, atrasoMs, null);
    }

    /** Responde {@code status} com um cabeçalho extra (ex.: {@code Retry-After: 1}). */
    static Acao comCabecalho(int status, String cabecalho) {
      return new Acao(status, false, 0, cabecalho);
    }

    static Acao ok() {
      return new Acao(200, false, 0);
    }

    static Acao derrubarConexao() {
      return new Acao(0, true, 0);
    }
  }

  /** Servidor TLS mínimo (HTTP/1.1 com keep-alive) que exige certificado de cliente. */
  static final class ServidorMtls implements AutoCloseable {
    final SSLServerSocket socket;
    final List<Visto> vistos = new CopyOnWriteArrayList<>();
    final List<String> falhasDeHandshake = new CopyOnWriteArrayList<>();
    final Map<String, AtomicInteger> contagem = new ConcurrentHashMap<>();
    volatile Function<Visto, Acao> decisor = v -> Acao.ok();

    ServidorMtls(TestPki pki, String[] protocolos) throws Exception {
      KeyManagerFactory kmf =
          KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
      kmf.init(carregar(pki.servidor), SENHA.toCharArray());
      TrustManagerFactory tmf =
          TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
      tmf.init(carregar(pki.confiancaDoServidor));
      SSLContext ctx = SSLContext.getInstance("TLS");
      ctx.init(kmf.getKeyManagers(), tmf.getTrustManagers(), null);

      socket =
          (SSLServerSocket)
              ctx.getServerSocketFactory()
                  .createServerSocket(0, 50, InetAddress.getByName("127.0.0.1"));
      socket.setNeedClientAuth(true);
      if (protocolos != null) {
        socket.setEnabledProtocols(protocolos);
      }
      Thread t = new Thread(this::aceitar, "servidor-mtls");
      t.setDaemon(true);
      t.start();
    }

    private void aceitar() {
      while (!socket.isClosed()) {
        try {
          Socket c = socket.accept();
          Thread t = new Thread(() -> conexao(c), "servidor-mtls-conexao");
          t.setDaemon(true);
          t.start();
        } catch (IOException e) {
          return;
        }
      }
    }

    static String linha(InputStream in) throws IOException {
      ByteArrayOutputStream sb = new ByteArrayOutputStream();
      int b;
      while ((b = in.read()) != -1) {
        if (b == '\n') {
          return sb.toString(StandardCharsets.ISO_8859_1);
        }
        if (b != '\r') {
          sb.write(b);
        }
      }
      return sb.size() == 0 ? null : sb.toString(StandardCharsets.ISO_8859_1);
    }

    private void conexao(Socket bruto) {
      try (SSLSocket s = (SSLSocket) bruto) {
        try {
          s.startHandshake();
        } catch (IOException e) {
          falhasDeHandshake.add(e.getClass().getSimpleName() + ": " + e.getMessage());
          return;
        }
        String cn = "?";
        try {
          cn = s.getSession().getPeerPrincipal().getName();
        } catch (Exception ignorado) {
          // sem certificado de cliente na sessão
        }
        InputStream in = s.getInputStream();
        OutputStream out = s.getOutputStream();
        while (true) {
          String inicio = linha(in);
          if (inicio == null) {
            return;
          }
          String[] partes = inicio.split(" ");
          Map<String, String> headers = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
          for (String l = linha(in); l != null && !l.isEmpty(); l = linha(in)) {
            int i = l.indexOf(':');
            headers.put(l.substring(0, i).trim(), l.substring(i + 1).trim());
          }
          int tamanho = Integer.parseInt(headers.getOrDefault("Content-Length", "0"));
          String corpo = new String(in.readNBytes(tamanho), StandardCharsets.UTF_8);
          Visto v =
              new Visto(
                  partes[0],
                  partes[1],
                  headers,
                  corpo,
                  s.getSession().getProtocol(),
                  cn,
                  s.getPort(),
                  System.nanoTime());
          vistos.add(v);
          contagem.computeIfAbsent(v.caminho(), k -> new AtomicInteger()).incrementAndGet();
          Acao acao = decisor.apply(v);
          if (acao.derrubar()) {
            return; // fecha a conexão sem responder
          }
          if (acao.atrasoMs() > 0) {
            Thread.sleep(acao.atrasoMs());
          }
          byte[] resp = acao.status() == 204 ? new byte[0] : "ok".getBytes(StandardCharsets.UTF_8);
          out.write(
              ("HTTP/1.1 "
                      + acao.status()
                      + " OK\r\nContent-Type: text/plain\r\n"
                      + (acao.cabecalho() == null ? "" : acao.cabecalho() + "\r\n")
                      + "Content-Length: "
                      + resp.length
                      + "\r\n\r\n")
                  .getBytes(StandardCharsets.ISO_8859_1));
          out.write(resp);
          out.flush();
        }
      } catch (IOException | InterruptedException ignorado) {
        // cliente encerrou a conexão
      }
    }

    int porta() {
      return socket.getLocalPort();
    }

    String url(String caminho) {
      return "https://127.0.0.1:" + porta() + caminho;
    }

    @Override
    public void close() throws IOException {
      socket.close();
    }
  }

  static KeyStore carregar(Path arquivo) throws Exception {
    KeyStore ks = KeyStore.getInstance("PKCS12");
    try (FileInputStream in = new FileInputStream(arquivo.toFile())) {
      ks.load(in, SENHA.toCharArray());
    }
    return ks;
  }

  private static void aguardar(BooleanSupplier condicao) throws InterruptedException {
    for (int i = 0; i < 40 && !condicao.getAsBoolean(); i++) {
      Thread.sleep(50);
    }
  }

  private static boolean causasContem(Throwable t, String trecho) {
    for (Throwable x = t; x != null; x = x.getCause()) {
      if (x.getMessage() != null && x.getMessage().contains(trecho)) {
        return true;
      }
    }
    return false;
  }

  // ---------------------------------------------------------------------------- fixtures

  TestPki pki;
  ServidorMtls servidor;
  private final Map<String, String> propriedadesAnteriores = new TreeMap<>();

  @BeforeAll
  void gerarPki() throws Exception {
    pki = TestPki.gerar(Files.createTempDirectory("mtls-pki"));
  }

  @BeforeEach
  void iniciarServidor() throws Exception {
    servidor = new ServidorMtls(pki, null);
    confiarEm(pki.confiancaDoCliente);
  }

  @AfterEach
  void encerrar() throws IOException {
    servidor.close();
    restaurarConfianca();
  }

  @AfterAll
  void fim() {
    restaurarConfianca();
  }

  private static final List<String> PROPRIEDADES_TLS =
      List.of(
          "javax.net.ssl.trustStore",
          "javax.net.ssl.trustStorePassword",
          "javax.net.ssl.trustStoreType");

  private void confiarEm(Path truststore) {
    for (String p : PROPRIEDADES_TLS) {
      String atual = System.getProperty(p);
      if (atual != null) {
        propriedadesAnteriores.putIfAbsent(p, atual);
      }
    }
    System.setProperty("javax.net.ssl.trustStore", truststore.toString());
    System.setProperty("javax.net.ssl.trustStorePassword", SENHA);
    System.setProperty("javax.net.ssl.trustStoreType", "PKCS12");
  }

  private void restaurarConfianca() {
    for (String p : PROPRIEDADES_TLS) {
      String antes = propriedadesAnteriores.get(p);
      if (antes == null) {
        System.clearProperty(p);
      } else {
        System.setProperty(p, antes);
      }
    }
  }

  private static MtlsConnectionSettings.MtlsConnectionSettingsBuilder configuracao() {
    return MtlsConnectionSettings.builder()
        .maxConnTotal(5)
        .maxConnPerRoute(5)
        .missingCertificateException(() -> new IllegalStateException("PFX ausente"))
        .exceptionWrapper((m, c) -> new IllegalArgumentException(m, c));
  }

  private RestClient cliente(Path pfx, MtlsConnectionSettings settings) throws IOException {
    return clienteComSenha(pfx, SENHA, settings);
  }

  private RestClient clienteComSenha(Path pfx, String senha, MtlsConnectionSettings settings)
      throws IOException {
    Base64FileDecoder decoder = mock(Base64FileDecoder.class);
    when(decoder.getPfxFile()).thenReturn(pfx == null ? null : pfx.toFile());
    MtlsRestClientFactory fabrica = new MtlsRestClientFactory(decoder);
    ReflectionTestUtils.setField(fabrica, "pfxPassword", senha);
    return fabrica.create(settings);
  }

  // ---------------------------------------------------------------------------- handshake

  @Test
  @DisplayName(
      "mTLS com certificado de cliente válido: 200, servidor enxerga o CN do cliente (TLS 1.3)")
  void mtlsValido() throws Exception {
    RestClient rt = cliente(pki.clienteValido, configuracao().build());

    ResponseEntity<String> r = get(rt, servidor.url("/ping"));

    assertThat(r.getStatusCode().value()).isEqualTo(200);
    assertThat(r.getBody()).isEqualTo("ok");
    Visto v = servidor.vistos.get(0);
    assertThat(v.cnCliente()).isEqualTo("CN=cliente-valido");
    assertThat(v.protocolo()).isEqualTo("TLSv1.3");
    assertThat(servidor.falhasDeHandshake).isEmpty();
  }

  @Test
  @DisplayName("Servidor só com TLS 1.2: o cliente negocia TLSv1.2")
  void tls12() throws Exception {
    servidor.close();
    servidor = new ServidorMtls(pki, new String[] {"TLSv1.2"});
    RestClient rt = cliente(pki.clienteValido, configuracao().build());

    get(rt, servidor.url("/ping"));

    assertThat(servidor.vistos.get(0).protocolo()).isEqualTo("TLSv1.2");
  }

  @Test
  @DisplayName("Servidor só com TLS 1.3: o cliente negocia TLSv1.3")
  void tls13() throws Exception {
    servidor.close();
    servidor = new ServidorMtls(pki, new String[] {"TLSv1.3"});
    RestClient rt = cliente(pki.clienteValido, configuracao().build());

    get(rt, servidor.url("/ping"));

    assertThat(servidor.vistos.get(0).protocolo()).isEqualTo("TLSv1.3");
  }

  @Test
  @DisplayName("Servidor só com TLS 1.1 (legado): o cliente recusa e nada chega ao handler")
  void tlsLegadoRecusado() throws Exception {
    servidor.close();
    servidor = new ServidorMtls(pki, new String[] {"TLSv1.1"});
    RestClient rt = cliente(pki.clienteValido, configuracao().build());

    assertThatThrownBy(() -> get(rt, servidor.url("/ping")))
        .isInstanceOf(ResourceAccessException.class);
    assertThat(servidor.vistos).isEmpty();
  }

  @Test
  @DisplayName("Cliente com certificado que o servidor NÃO confia: o servidor recusa no handshake")
  void clienteIntruso() throws Exception {
    RestClient rt = cliente(pki.clienteIntruso, configuracao().build());

    assertThatThrownBy(() -> get(rt, servidor.url("/ping")))
        .isInstanceOf(ResourceAccessException.class);

    aguardar(() -> !servidor.falhasDeHandshake.isEmpty());
    assertThat(servidor.vistos).isEmpty();
    assertThat(servidor.falhasDeHandshake).isNotEmpty();
    assertThat(servidor.falhasDeHandshake.get(0)).containsIgnoringCase("certif");
  }

  @Test
  @DisplayName(
      "Cliente com certificado EXPIRADO (emitido pela AC confiável): o servidor recusa por validade")
  void clienteExpirado() throws Exception {
    RestClient rt = cliente(pki.clienteExpirado, configuracao().build());

    assertThatThrownBy(() -> get(rt, servidor.url("/ping")))
        .isInstanceOf(ResourceAccessException.class);

    aguardar(() -> !servidor.falhasDeHandshake.isEmpty());
    assertThat(servidor.vistos).isEmpty();
    assertThat(servidor.falhasDeHandshake).isNotEmpty();
    assertThat(servidor.falhasDeHandshake.get(0).toLowerCase())
        .containsAnyOf("validity", "expired", "notafter");
  }

  @Test
  @DisplayName(
      "Servidor com certificado em que o cliente NÃO confia: falha PKIX no lado do cliente")
  void servidorNaoConfiavel() throws Exception {
    confiarEm(pki.confiancaOutra);
    RestClient rt = cliente(pki.clienteValido, configuracao().build());

    assertThatThrownBy(() -> get(rt, servidor.url("/ping")))
        .isInstanceOf(ResourceAccessException.class)
        .satisfies(e -> assertThat(causasContem(e, "PKIX path building failed")).isTrue());
    assertThat(servidor.vistos).isEmpty();
  }

  // ---------------------------------------------------------------------------- configuração

  @Test
  @DisplayName(
      "PFX ausente: lança a exceção de negócio da integração (missingCertificateException)")
  void pfxAusente() {
    assertThatThrownBy(() -> cliente(null, configuracao().build()))
        .isInstanceOf(IllegalStateException.class)
        .hasMessage("PFX ausente");
  }

  @Test
  @DisplayName(
      "Senha do PFX errada: exceção de negócio com mensagem fixa, sem vazar detalhes na mensagem")
  void senhaErrada() {
    assertThatThrownBy(() -> clienteComSenha(pki.clienteValido, "errada", configuracao().build()))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessage(
            "Falha ao configurar a conexão segura (mTLS). Consulte os logs do servidor para detalhes.")
        .hasCauseInstanceOf(IOException.class);
  }

  @Test
  @DisplayName("Headers padrão da integração são enviados em toda requisição")
  void headersPadrao() throws Exception {
    RestClient rt =
        cliente(
            pki.clienteValido,
            configuracao()
                .defaultHeaders(
                    List.of(
                        new BasicHeader("X-Integracao", "sicoob"),
                        new BasicHeader("User-Agent", "Hortifruti-SL/1.0")))
                .build());

    get(rt, servidor.url("/h"));

    Visto v = servidor.vistos.get(0);
    assertThat(v.headers()).containsEntry("X-Integracao", "sicoob");
    assertThat(v.headers()).containsEntry("User-Agent", "Hortifruti-SL/1.0");
  }

  // ---------------------------------------------------------------------------- pool

  @Test
  @DisplayName(
      "Pool: com certificado de cliente a conexão NÃO é reaproveitada (user token do HttpClient)")
  void poolNaoReaproveitaConexaoComCertificadoDeCliente() throws Exception {
    // COMPORTAMENTO ATUAL (caracterizado, não corrigido neste PR): o HttpClient 5 amarra a conexão
    // ao "user token" (o principal TLS do certificado de cliente); como cada chamada do
    // RestClient usa um contexto novo, o token não casa e cada requisição abre uma conexão (e um
    // handshake
    // mTLS) novos. O controle abaixo prova a causa: com NoopUserTokenHandler a mesma conexão é
    // reaproveitada.
    RestClient rt = cliente(pki.clienteValido, configuracao().build());

    get(rt, servidor.url("/a"));
    get(rt, servidor.url("/b"));
    get(rt, servidor.url("/c"));

    assertThat(servidor.vistos).hasSize(3);
    assertThat(servidor.vistos.stream().map(Visto::portaRemota).distinct().count())
        .as("conexões distintas para 3 requisições seguidas")
        .isEqualTo(3);

    servidor.vistos.clear();
    try (var controle = clienteHcSemUserToken()) {
      for (String c : List.of("/x", "/y", "/z")) {
        controle.execute(
            new org.apache.hc.client5.http.classic.methods.HttpGet(servidor.url(c)),
            r -> org.apache.hc.core5.http.io.entity.EntityUtils.toString(r.getEntity()));
      }
    }
    assertThat(servidor.vistos.stream().map(Visto::portaRemota).distinct().count())
        .as("controle com NoopUserTokenHandler reaproveita a conexão")
        .isEqualTo(1);
  }

  private org.apache.hc.client5.http.impl.classic.CloseableHttpClient clienteHcSemUserToken()
      throws Exception {
    KeyManagerFactory kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
    kmf.init(carregar(pki.clienteValido), SENHA.toCharArray());
    SSLContext sc = SSLContext.getInstance("TLS");
    sc.init(kmf.getKeyManagers(), null, null);
    var tls =
        org.apache.hc.client5.http.ssl.ClientTlsStrategyBuilder.create()
            .setSslContext(sc)
            .buildClassic();
    var cm =
        org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManagerBuilder.create()
            .setTlsSocketStrategy(tls)
            .build();
    return org.apache.hc.client5.http.impl.classic.HttpClients.custom()
        .setConnectionManager(cm)
        .setUserTokenHandler(org.apache.hc.client5.http.impl.NoopUserTokenHandler.INSTANCE)
        .build();
  }

  // ---------------------------------------------------------------------------- retry

  @Test
  @DisplayName("Erro de I/O: GET (idempotente) é repetido uma vez; POST não é repetido")
  void retryDeIo() throws Exception {
    RestClient rt = cliente(pki.clienteValido, configuracao().build());
    servidor.decisor =
        v ->
            v.caminho().startsWith("/retry") && servidor.contagem.get(v.caminho()).get() == 1
                ? Acao.derrubarConexao()
                : Acao.ok();

    long ini = System.nanoTime();
    ResponseEntity<String> get = get(rt, servidor.url("/retry-get"));
    long msTotal = (System.nanoTime() - ini) / 1_000_000;

    assertThat(get.getStatusCode().value()).isEqualTo(200);
    List<Visto> gets =
        servidor.vistos.stream().filter(v -> v.caminho().equals("/retry-get")).toList();
    assertThat(gets).hasSize(2);
    long intervaloMs = (gets.get(1).nanos() - gets.get(0).nanos()) / 1_000_000;
    // Informativo (não é assertiva): o intervalo entre a tentativa e o retry muda entre versões do
    // HttpClient (a 5.7 passa a pausar 1 s por padrão antes de repetir após erro de I/O).
    System.out.println(
        "[mtls-retry] GET repetido após " + intervaloMs + " ms (total " + msTotal + " ms)");

    assertThatThrownBy(() -> post(rt, servidor.url("/retry-post")))
        .isInstanceOf(ResourceAccessException.class);
    assertThat(servidor.contagem.get("/retry-post").get()).isEqualTo(1);
  }

  // ---------------------------------------------------------------------------- B0: status e
  // Retry-After

  private static ResponseEntity<String> get(RestClient rt, String url) {
    return rt.get().uri(url).retrieve().toEntity(String.class);
  }

  private static ResponseEntity<String> post(RestClient rt, String url) {
    return rt.post().uri(url).body("x").retrieve().toEntity(String.class);
  }

  private ResponseEntity<String> tentar(RestClient rt, String url, HttpMethod metodo) {
    return rt.method(metodo).uri(url).body("x").retrieve().toEntity(String.class);
  }

  @org.junit.jupiter.params.ParameterizedTest(
      name = "HTTP {0} sem Retry-After: {1} requisição(ões)")
  @org.junit.jupiter.params.provider.CsvSource({
    "400,1", "401,1", "403,1", "404,1", "500,1", "429,2", "503,2"
  })
  @DisplayName(
      "B0: erro HTTP chega como HttpStatusCodeException; o Apache repete UMA vez só 429/503 (após 1 s,"
          + " mesmo sem Retry-After) e nenhum outro status")
  void statusDeErro(int status, int requisicoes) throws Exception {
    RestClient rt = cliente(pki.clienteValido, configuracao().build());
    servidor.decisor = v -> new Acao(status, false, 0);

    assertThatThrownBy(() -> get(rt, servidor.url("/erro")))
        .isInstanceOf(org.springframework.web.client.HttpStatusCodeException.class)
        .satisfies(
            e ->
                assertThat(
                        ((org.springframework.web.client.HttpStatusCodeException) e)
                            .getStatusCode()
                            .value())
                    .isEqualTo(status));
    assertThat(servidor.contagem.get("/erro").get()).isEqualTo(requisicoes);
  }

  @Test
  @DisplayName("B0: HTTP 204 em GET e POST: corpo nulo, uma requisição")
  void semConteudo() throws Exception {
    RestClient rt = cliente(pki.clienteValido, configuracao().build());
    servidor.decisor = v -> new Acao(204, false, 0);

    ResponseEntity<String> get = get(rt, servidor.url("/204"));
    ResponseEntity<String> post = post(rt, servidor.url("/204p"));

    assertThat(get.getStatusCode().value()).isEqualTo(204);
    assertThat(get.getBody()).isNull();
    assertThat(post.getStatusCode().value()).isEqualTo(204);
    assertThat(post.getBody()).isNull();
    assertThat(servidor.contagem.get("/204").get()).isEqualTo(1);
    assertThat(servidor.contagem.get("/204p").get()).isEqualTo(1);
  }

  @org.junit.jupiter.params.ParameterizedTest(name = "{0} {1} com Retry-After: 1")
  @org.junit.jupiter.params.provider.CsvSource({
    "GET,429",
    "GET,503",
    "POST,429",
    "POST,503",
    "DELETE,503"
  })
  @DisplayName("B0: Retry-After em 429/503 — registra se o Apache repete e quanto espera")
  void retryAfter(String metodo, int status) throws Exception {
    RestClient rt = cliente(pki.clienteValido, configuracao().build());
    String caminho = "/ra-" + metodo + status;
    servidor.decisor =
        v ->
            v.caminho().equals(caminho) && servidor.contagem.get(caminho).get() == 1
                ? Acao.comCabecalho(status, "Retry-After: 1")
                : Acao.ok();

    long ini = System.nanoTime();
    Object desfecho;
    try {
      desfecho =
          tentar(rt, servidor.url(caminho), HttpMethod.valueOf(metodo)).getStatusCode().value();
    } catch (org.springframework.web.client.HttpStatusCodeException e) {
      desfecho = "HttpStatusCodeException " + e.getStatusCode().value();
    }
    long ms = (System.nanoTime() - ini) / 1_000_000;
    int chegaram = servidor.contagem.get(caminho).get();

    System.out.println(
        "[mtls-retry-after] "
            + metodo
            + " "
            + status
            + " -> "
            + desfecho
            + ", requisicoes="
            + chegaram
            + ", ms="
            + ms);
    com.hortifruti.sl.hortifruti.support.Caracterizacao.conferir(
        "mtlsRetryAfter." + metodo + "." + status, desfecho + " | servidor=" + chegaram);
  }

  // ---------------------------------------------------------------------------- B0: pool e
  // keep-alive

  @Test
  @DisplayName(
      "B0: pool com 1 conexão serializa 2 requisições concorrentes na MESMA conexão (keep-alive)")
  void poolDeUmaConexaoSerializa() throws Exception {
    RestClient rt =
        cliente(pki.clienteValido, configuracao().maxConnTotal(1).maxConnPerRoute(1).build());
    servidor.decisor = v -> v.caminho().equals("/lento") ? new Acao(200, false, 600) : Acao.ok();

    java.util.concurrent.ExecutorService ex = java.util.concurrent.Executors.newFixedThreadPool(2);
    try {
      var a = ex.submit(() -> get(rt, servidor.url("/lento")));
      var b = ex.submit(() -> get(rt, servidor.url("/lento")));
      assertThat(a.get().getStatusCode().value()).isEqualTo(200);
      assertThat(b.get().getStatusCode().value()).isEqualTo(200);
    } finally {
      ex.shutdownNow();
    }

    List<Visto> vistos =
        servidor.vistos.stream().filter(v -> v.caminho().equals("/lento")).toList();
    assertThat(vistos).hasSize(2);
    assertThat(vistos.get(0).portaRemota()).isNotEqualTo(vistos.get(1).portaRemota());
    long intervaloMs = (vistos.get(1).nanos() - vistos.get(0).nanos()) / 1_000_000;
    assertThat(intervaloMs).isGreaterThanOrEqualTo(500); // a 2ª só saiu depois da 1ª terminar
  }

  @Test
  @DisplayName(
      "B0: conexão recusada: ResourceAccessException(HttpHostConnectException), sem requisição")
  void conexaoRecusada() throws Exception {
    RestClient rt = cliente(pki.clienteValido, configuracao().build());
    int portaFechada = com.hortifruti.sl.hortifruti.support.LoopbackHttp.portaFechada();

    assertThatThrownBy(() -> get(rt, "https://127.0.0.1:" + portaFechada + "/x"))
        .isInstanceOf(ResourceAccessException.class)
        .hasRootCauseInstanceOf(java.net.ConnectException.class);
    assertThat(servidor.vistos).isEmpty();
  }

  // ---------------------------------------------------------------------------- B4: clientes reais

  private MtlsRestClientFactory fabricaReal() {
    Base64FileDecoder decoder = mock(Base64FileDecoder.class);
    when(decoder.getPfxFile()).thenReturn(pki.clienteValido.toFile());
    MtlsRestClientFactory fabrica = new MtlsRestClientFactory(decoder);
    ReflectionTestUtils.setField(fabrica, "pfxPassword", SENHA);
    return fabrica;
  }

  /** Entrega a requisição (URL real do banco) ao servidor mTLS de teste, em 127.0.0.1. */
  private static org.springframework.http.client.ClientHttpRequestInterceptor paraServidor(
      int porta) {
    return (request, body, execution) ->
        execution.execute(
            new org.springframework.http.client.support.HttpRequestWrapper(request) {
              @Override
              public java.net.URI getURI() {
                java.net.URI u = super.getURI();
                String q = u.getRawQuery() == null ? "" : "?" + u.getRawQuery();
                return java.net.URI.create("https://127.0.0.1:" + porta + u.getRawPath() + q);
              }
            },
            body);
  }

  private interface Chamada {
    void run() throws Exception;
  }

  private static void ignorandoFalha(Chamada c) {
    try {
      c.run();
    } catch (Exception esperado) {
      // o servidor de teste responde "ok" (não-JSON): só importa a requisição que saiu
    }
  }

  @Test
  @DisplayName(
      "B4: o que BB, Sicoob e Billet enviam de fato (beans mTLS REAIS + headers padrão do Apache)")
  void requisicoesDosBancosComBeansReais() throws Exception {
    MtlsRestClientFactory fabrica = fabricaReal();
    RestClient bb =
        new BBSSLConfig(fabrica)
            .bbRestClient()
            .mutate()
            .requestInterceptor(paraServidor(servidor.porta()))
            .build();
    RestClient billet =
        new BilletSSLConfig(fabrica)
            .billetRestClient()
            .mutate()
            .requestInterceptor(paraServidor(servidor.porta()))
            .build();
    tools.jackson.databind.ObjectMapper mapper = new tools.jackson.databind.ObjectMapper();

    BBToken bbToken = new BBToken(bb, mapper);
    ReflectionTestUtils.setField(bbToken, "ambiente", "hml");
    ReflectionTestUtils.setField(bbToken, "basicAuth", "BASE64CRED");
    ReflectionTestUtils.setField(bbToken, "scope", "extrato-info");
    BBToken bbTokenMock = mock(BBToken.class);
    when(bbTokenMock.getAccessToken()).thenReturn("t1");
    BBExtratoClient bbExtrato = new BBExtratoClient(bb, bbTokenMock, mapper);
    ReflectionTestUtils.setField(bbExtrato, "ambiente", "hml");
    ReflectionTestUtils.setField(bbExtrato, "appKey", "KEY");
    ReflectionTestUtils.setField(bbExtrato, "agencia", "00001234");
    ReflectionTestUtils.setField(bbExtrato, "conta", "000005678");
    ReflectionTestUtils.setField(bbExtrato, "mciteste", "MCI");

    EgressIpLogger egress = mock(EgressIpLogger.class);
    when(egress.currentEgressIp()).thenReturn("0.0.0.0");
    SicoobToken sicoobToken = new SicoobToken(billet, mapper, egress);
    ReflectionTestUtils.setField(sicoobToken, "clientId", "cid");
    ReflectionTestUtils.setField(sicoobToken, "authUrl", "https://auth.sicoob.test/token");
    ReflectionTestUtils.setField(sicoobToken, "scope", "cobranca_boletos_consultar");
    SicoobToken sicoobTokenMock = mock(SicoobToken.class);
    when(sicoobTokenMock.getAccessToken()).thenReturn("t1");
    SicoobExtratoClient sicoobExtrato = new SicoobExtratoClient(billet, sicoobTokenMock, mapper);
    ReflectionTestUtils.setField(sicoobExtrato, "apiUrl", "https://api.sicoob.test");
    ReflectionTestUtils.setField(sicoobExtrato, "clientId", "cid");
    RestClient billetBoleto =
        new BilletSSLConfig(fabrica)
            .billetBoletoRestClient()
            .mutate()
            .requestInterceptor(paraServidor(servidor.porta()))
            .build();
    BilletHttpClient boleto = new BilletHttpClient(billetBoleto, sicoobTokenMock, mapper);
    ReflectionTestUtils.setField(boleto, "apiUrl", "https://api.sicoob.test");

    String[] ops = {
      "bbToken",
      "bbExtrato",
      "sicoobToken",
      "sicoobExtrato",
      "billetGet",
      "billetPost",
      "billetPostCancel",
      "billetPut",
      "billetDelete",
      "billetGetWithResponse"
    };
    ignorandoFalha(bbToken::getAccessToken);
    ignorandoFalha(() -> bbExtrato.getExtratoPage(1, "01052025", "31052025"));
    ignorandoFalha(sicoobToken::getAccessToken);
    ignorandoFalha(() -> sicoobExtrato.getExtrato(5, 2025, 123L, 1, 15));
    ignorandoFalha(() -> boleto.get("/boletos/1"));
    ignorandoFalha(() -> boleto.post("/boletos", Map.of("seuNumero", "1")));
    ignorandoFalha(() -> boleto.postCancel("/boletos/1/baixar", Map.of("a", "b")));
    ignorandoFalha(() -> boleto.put("/boletos/1", Map.of("x", "y")));
    ignorandoFalha(() -> boleto.delete("/boletos/1"));
    ignorandoFalha(() -> boleto.getWithResponse("/boletos?x=1"));

    assertThat(servidor.vistos).hasSize(ops.length);
    for (int i = 0; i < ops.length; i++) {
      Visto v = servidor.vistos.get(i);
      String auth = v.headers().get("Authorization");
      com.hortifruti.sl.hortifruti.support.Caracterizacao.conferir(
          "bancosMtls." + ops[i],
          v.metodo()
              + " "
              + v.caminho()
              + " | ct="
              + v.headers().get("Content-Type")
              + " | accept="
              + v.headers().get("Accept")
              + " | ua="
              // a versão exata do JDK faz parte do UA padrão do Apache e muda entre máquinas e CI
              + String.valueOf(v.headers().get("User-Agent"))
                  .replaceAll("\\(Java/[^)]*\\)", "(Java/*)")
              + " | auth="
              + (auth == null ? null : auth.split(" ")[0])
              + " | client_id="
              + v.headers().get("client_id")
              + " | mci="
              + v.headers().get("x-br-com-bb-ipa-mciteste")
              + " | corpo="
              + v.corpo());
    }
  }

  // ------------------------------------------------- retry de status por cliente/operação (beans
  // reais)

  /** Os clientes REAIS de produção, ligados ao servidor mTLS de teste. */
  private final class ClientesReais {
    final BilletHttpClient boleto;
    final SicoobToken sicoobToken;
    final SicoobExtratoClient sicoobExtrato;
    final BBToken bbToken;
    final BBExtratoClient bbExtrato;
    final SicoobToken tokenMock = mock(SicoobToken.class);

    ClientesReais() throws Exception {
      MtlsRestClientFactory fabrica = fabricaReal();
      var aoServidor = paraServidor(servidor.porta());
      RestClient bb =
          new BBSSLConfig(fabrica).bbRestClient().mutate().requestInterceptor(aoServidor).build();
      BilletSSLConfig cfg = new BilletSSLConfig(fabrica);
      RestClient billet = cfg.billetRestClient().mutate().requestInterceptor(aoServidor).build();
      RestClient billetBoleto =
          cfg.billetBoletoRestClient().mutate().requestInterceptor(aoServidor).build();
      tools.jackson.databind.ObjectMapper mapper = new tools.jackson.databind.ObjectMapper();
      when(tokenMock.getAccessToken()).thenReturn("t1");

      boleto = new BilletHttpClient(billetBoleto, tokenMock, mapper);
      ReflectionTestUtils.setField(boleto, "apiUrl", "https://api.sicoob.test");
      EgressIpLogger egress = mock(EgressIpLogger.class);
      when(egress.currentEgressIp()).thenReturn("0.0.0.0");
      sicoobToken = new SicoobToken(billet, mapper, egress);
      ReflectionTestUtils.setField(sicoobToken, "clientId", "cid");
      ReflectionTestUtils.setField(sicoobToken, "authUrl", "https://auth.sicoob.test/token");
      ReflectionTestUtils.setField(sicoobToken, "scope", "s");
      sicoobExtrato = new SicoobExtratoClient(billet, tokenMock, mapper);
      ReflectionTestUtils.setField(sicoobExtrato, "apiUrl", "https://api.sicoob.test");
      ReflectionTestUtils.setField(sicoobExtrato, "clientId", "cid");
      bbToken = new BBToken(bb, mapper);
      ReflectionTestUtils.setField(bbToken, "ambiente", "hml");
      ReflectionTestUtils.setField(bbToken, "basicAuth", "CRED");
      ReflectionTestUtils.setField(bbToken, "scope", "extrato-info");
      BBToken bbTokenMock = mock(BBToken.class);
      when(bbTokenMock.getAccessToken()).thenReturn("t1");
      bbExtrato = new BBExtratoClient(bb, bbTokenMock, mapper);
      ReflectionTestUtils.setField(bbExtrato, "ambiente", "hml");
      ReflectionTestUtils.setField(bbExtrato, "appKey", "KEY");
      ReflectionTestUtils.setField(bbExtrato, "agencia", "1");
      ReflectionTestUtils.setField(bbExtrato, "conta", "2");
      ReflectionTestUtils.setField(bbExtrato, "mciteste", "MCI");
    }
  }

  /** Requisições que o servidor recebeu ao executar a chamada. */
  private int requisicoes(Chamada chamada) {
    servidor.vistos.clear();
    ignorandoFalha(chamada);
    return servidor.vistos.size();
  }

  private static String cabecalho(String retryAfter) {
    return retryAfter.isEmpty() ? null : "Retry-After: " + retryAfter;
  }

  @org.junit.jupiter.params.ParameterizedTest(
      name = "POST de boleto {0} Retry-After=[{1}]: 1 requisição")
  @org.junit.jupiter.params.provider.CsvSource(
      value = {"429,", "503,", "429,1", "503,1"},
      nullValues = "")
  @DisplayName("Billet: POST de emissão e de baixa NÃO são repetidos pelo Apache em 429/503")
  void billetPostNaoRepeteEmStatus(int status, String retryAfter) throws Exception {
    ClientesReais c = new ClientesReais();
    servidor.decisor =
        v -> Acao.comCabecalho(status, cabecalho(retryAfter == null ? "" : retryAfter));

    assertThat(requisicoes(() -> c.boleto.post("/boletos", Map.of("seuNumero", "1"))))
        .as("emissão")
        .isEqualTo(1);
    assertThat(requisicoes(() -> c.boleto.postCancel("/boletos/1/baixar", Map.of("a", "b"))))
        .as("baixa")
        .isEqualTo(1);
  }

  @org.junit.jupiter.params.ParameterizedTest(
      name = "{0}: HTTP {1} => 2 requisições (retry padrão preservado)")
  @org.junit.jupiter.params.provider.CsvSource({
    "billetGet,429", "billetGet,503", "billetPut,429", "billetDelete,503",
    "sicoobToken,429", "sicoobToken,503", "sicoobExtrato,429", "sicoobExtrato,503",
    "bbToken,429", "bbToken,503", "bbExtrato,429", "bbExtrato,503"
  })
  @DisplayName("Tudo que não é POST de boleto mantém o retry padrão (1 repetição) em 429/503")
  void demaisOperacoesMantemRetry(String operacao, int status) throws Exception {
    ClientesReais c = new ClientesReais();
    servidor.decisor = v -> Acao.comCabecalho(status, null);

    Chamada chamada =
        switch (operacao) {
          case "billetGet" -> () -> c.boleto.get("/boletos/1");
          case "billetPut" -> () -> c.boleto.put("/boletos/1", Map.of("x", "y"));
          case "billetDelete" -> () -> c.boleto.delete("/boletos/1");
          case "sicoobToken" -> c.sicoobToken::getAccessToken;
          case "sicoobExtrato" -> () -> c.sicoobExtrato.getExtrato(5, 2025, 123L, 1, 15);
          case "bbToken" -> c.bbToken::getAccessToken;
          default -> () -> c.bbExtrato.getExtratoPage(1, "01052025", "31052025");
        };

    assertThat(requisicoes(chamada)).isEqualTo(2);
  }

  @Test
  @DisplayName("Retry-After continua honrado onde há retry (GET do Billet e token do Sicoob)")
  void retryAfterContinuaOndeHaRetry() throws Exception {
    ClientesReais c = new ClientesReais();
    servidor.decisor = v -> Acao.comCabecalho(503, "Retry-After: 1");

    assertThat(requisicoes(() -> c.boleto.get("/boletos/1"))).isEqualTo(2);
    assertThat(requisicoes(c.sicoobToken::getAccessToken)).isEqualTo(2);
  }

  @Test
  @DisplayName("Erro de I/O não muda: POST do Billet 1 requisição; GET do Billet 1 repetição")
  void erroDeIoNaoMudou() throws Exception {
    ClientesReais c = new ClientesReais();
    servidor.decisor = v -> Acao.derrubarConexao();

    assertThat(requisicoes(() -> c.boleto.post("/boletos", Map.of("seuNumero", "1")))).isEqualTo(1);
    assertThat(requisicoes(() -> c.boleto.get("/boletos/1"))).isEqualTo(2);
  }

  @Test
  @DisplayName(
      "Retry de autenticação pós-401 (da aplicação) continua: POST do Billet = 2 requisições")
  void retryPos401Continua() throws Exception {
    ClientesReais c = new ClientesReais();
    servidor.decisor = v -> new Acao(401, false, 0);

    assertThat(requisicoes(() -> c.boleto.post("/boletos", Map.of("seuNumero", "1")))).isEqualTo(2);
    org.mockito.Mockito.verify(c.tokenMock).invalidateToken();
  }

  @Test
  @DisplayName(
      "A política nova só vale para respostas a POST: PUT/DELETE/GET ficam no padrão do Apache")
  void estrategiaDelegaAoPadrao() {
    var estrategia = new NoPostStatusRetryStrategy();
    var padrao = new org.apache.hc.client5.http.impl.DefaultHttpRequestRetryStrategy();
    for (var metodo : new String[] {"GET", "PUT", "DELETE", "POST"}) {
      var ctx = org.apache.hc.client5.http.protocol.HttpClientContext.create();
      ctx.setRequest(new org.apache.hc.core5.http.message.BasicHttpRequest(metodo, "/x"));
      for (int status : new int[] {429, 503, 500, 502, 404}) {
        var resposta = new org.apache.hc.core5.http.message.BasicHttpResponse(status);
        boolean esperado = metodo.equals("POST") ? false : padrao.retryRequest(resposta, 1, ctx);
        assertThat(estrategia.retryRequest(resposta, 1, ctx))
            .as(metodo + " " + status)
            .isEqualTo(esperado);
        assertThat(estrategia.getRetryInterval(resposta, 1, ctx))
            .isEqualTo(padrao.getRetryInterval(resposta, 1, ctx));
      }
    }
  }

  // ---------------------------------------------------------------------------- proxy

  /**
   * Proxy HTTP mínimo com túnel CONNECT e desafio 407 (Basic), para provar o mTLS ponta a ponta.
   */
  static final class ProxyConnect implements AutoCloseable {
    final ServerSocket ss;
    final List<String> connects = new CopyOnWriteArrayList<>();
    final List<String> autorizacoes = new CopyOnWriteArrayList<>();
    final String esperado;

    ProxyConnect(String usuario, String senha) throws IOException {
      ss = new ServerSocket(0, 50, InetAddress.getLoopbackAddress());
      esperado =
          "Basic "
              + Base64.getEncoder()
                  .encodeToString((usuario + ":" + senha).getBytes(StandardCharsets.UTF_8));
      Thread t = new Thread(this::aceitar, "proxy-teste");
      t.setDaemon(true);
      t.start();
    }

    int porta() {
      return ss.getLocalPort();
    }

    private void aceitar() {
      while (!ss.isClosed()) {
        try {
          Socket c = ss.accept();
          Thread t = new Thread(() -> atender(c), "proxy-conexao");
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
          String primeira = ServidorMtls.linha(in);
          if (primeira == null) {
            return;
          }
          String auth = null;
          for (String l = ServidorMtls.linha(in);
              l != null && !l.isEmpty();
              l = ServidorMtls.linha(in)) {
            if (l.toLowerCase().startsWith("proxy-authorization:")) {
              auth = l.substring(l.indexOf(':') + 1).trim();
            }
          }
          if (!primeira.startsWith("CONNECT ")) {
            return;
          }
          if (auth == null) {
            out.write(
                ("HTTP/1.1 407 Proxy Authentication Required\r\n"
                        + "Proxy-Authenticate: Basic realm=\"teste\"\r\nContent-Length: 0\r\n\r\n")
                    .getBytes(StandardCharsets.US_ASCII));
            out.flush();
            continue;
          }
          autorizacoes.add(auth);
          connects.add(primeira.split(" ")[1]);
          if (!auth.equals(esperado)) {
            out.write(
                "HTTP/1.1 403 Forbidden\r\nContent-Length: 0\r\n\r\n"
                    .getBytes(StandardCharsets.US_ASCII));
            out.flush();
            return;
          }
          String[] hp = primeira.split(" ")[1].split(":");
          try (Socket destino = new Socket(hp[0], Integer.parseInt(hp[1]))) {
            out.write(
                "HTTP/1.1 200 Connection Established\r\n\r\n".getBytes(StandardCharsets.US_ASCII));
            out.flush();
            Thread ida = new Thread(() -> copiar(c, destino));
            ida.setDaemon(true);
            ida.start();
            copiar(destino, c);
          }
          return;
        }
      } catch (IOException ignorado) {
        // conexão encerrada
      }
    }

    private static void copiar(Socket de, Socket para) {
      try {
        InputStream in = de.getInputStream();
        OutputStream out = para.getOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) != -1) {
          out.write(buf, 0, n);
          out.flush();
        }
      } catch (IOException ignorado) {
        // fechado pelo outro lado
      }
    }

    @Override
    public void close() throws IOException {
      ss.close();
    }
  }

  @Test
  @DisplayName(
      "Proxy com usuário:senha: CONNECT autenticado (após 407) e mTLS ponta a ponta pelo túnel")
  void viaProxyComAutenticacao() throws Exception {
    try (ProxyConnect proxy = new ProxyConnect("usuario", "s3nha")) {
      RestClient rt =
          cliente(
              pki.clienteValido,
              configuracao().proxyUrl("http://usuario:s3nha@127.0.0.1:" + proxy.porta()).build());

      ResponseEntity<String> r = get(rt, servidor.url("/pelo-proxy"));

      assertThat(r.getStatusCode().value()).isEqualTo(200);
      assertThat(proxy.connects).containsExactly("127.0.0.1:" + servidor.porta());
      assertThat(proxy.autorizacoes).containsExactly(proxy.esperado);
      assertThat(servidor.vistos.get(0).cnCliente())
          .as("o certificado de cliente chegou ao destino, não ao proxy")
          .isEqualTo("CN=cliente-valido");
    }
  }

  @Test
  @DisplayName("URL de proxy sem host é rejeitada com IllegalArgumentException")
  void proxyInvalido() {
    assertThatThrownBy(
            () -> cliente(pki.clienteValido, configuracao().proxyUrl("http://:8080").build()))
        .isInstanceOf(IllegalArgumentException.class);
  }

  // ---------------------------------------------------------------------------- timeouts (opt-in)

  @Test
  @EnabledIfSystemProperty(named = "mtls.slow", matches = "true")
  @DisplayName("(lento, opt-in) Resposta que demora mais de 30 s estoura o timeout de leitura")
  void timeoutDeLeitura() throws Exception {
    RestClient rt = cliente(pki.clienteValido, configuracao().build());
    servidor.decisor = v -> new Acao(200, false, 33_000);

    long ini = System.nanoTime();
    assertThatThrownBy(() -> get(rt, servidor.url("/lento")))
        .isInstanceOf(ResourceAccessException.class)
        .hasRootCauseInstanceOf(java.net.SocketTimeoutException.class);
    long segundos = (System.nanoTime() - ini) / 1_000_000_000;

    System.out.println("[mtls-timeout] leitura estourou após ~" + segundos + " s");
    assertThat(segundos).isBetween(29L, 32L);
  }
}
