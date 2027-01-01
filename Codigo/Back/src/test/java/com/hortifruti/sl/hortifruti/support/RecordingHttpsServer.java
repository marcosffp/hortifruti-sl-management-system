package com.hortifruti.sl.hortifruti.support;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpsConfigurator;
import com.sun.net.httpserver.HttpsServer;
import java.io.FileInputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.util.ArrayDeque;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.TreeMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Function;
import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;

/**
 * Servidor HTTPS local (loopback, porta efêmera, certificado autoassinado gerado na hora com {@code
 * keytool}) para testes de "wire" de clientes que falam com serviços HTTPS (ex.: R2/S3). Registra
 * as requisições e responde conforme um roteiro, como {@link RecordingHttpServer}.
 *
 * <p>Para o cliente confiar no certificado, use {@link #confiarNoCertificado()} (define as
 * propriedades {@code javax.net.ssl.trustStore*}, que o {@code TrustManagerFactory} padrão relê
 * quando mudam) e {@link #restaurarConfiancaPadrao()} ao terminar. O certificado vale só 2 dias e a
 * chave nunca sai do diretório temporário do teste.
 */
public final class RecordingHttpsServer implements AutoCloseable {

  /** Requisição recebida. Os nomes de header são comparados sem diferenciar maiúsculas. */
  public record Requisicao(String metodo, String uri, Map<String, String> headers, String corpo) {
    public String caminho() {
      int i = uri.indexOf('?');
      return i < 0 ? uri : uri.substring(0, i);
    }

    public String header(String nome) {
      return headers.get(nome);
    }
  }

  /** Resposta a enviar. */
  public record Resposta(int status, Map<String, String> headers, String corpo) {
    public static Resposta de(int status, String corpo) {
      return new Resposta(status, Map.of(), corpo);
    }

    public static Resposta comHeaders(int status, Map<String, String> headers, String corpo) {
      return new Resposta(status, headers, corpo);
    }

    public static Resposta xml(int status, String corpo) {
      return new Resposta(status, Map.of("Content-Type", "application/xml"), corpo);
    }
  }

  private static final String SENHA = "changeit";
  private static final String[] PROPRIEDADES_TLS = {
    "javax.net.ssl.trustStore", "javax.net.ssl.trustStorePassword", "javax.net.ssl.trustStoreType"
  };

  private final HttpsServer servidor;
  private final Path keystore;
  private final Queue<Resposta> roteiro = new ArrayDeque<>();
  private final List<Requisicao> requisicoes = new CopyOnWriteArrayList<>();
  private volatile Function<Requisicao, Resposta> padrao;
  private final Map<String, String> propriedadesAnteriores = new TreeMap<>();

  private RecordingHttpsServer(HttpsServer servidor, Path keystore) {
    this.servidor = servidor;
    this.keystore = keystore;
  }

  public static RecordingHttpsServer iniciar(Path dirTemporario) throws Exception {
    Path ks = dirTemporario.resolve("servidor-local.p12");
    gerarKeystore(ks);
    KeyStore keyStore = KeyStore.getInstance("PKCS12");
    try (FileInputStream in = new FileInputStream(ks.toFile())) {
      keyStore.load(in, SENHA.toCharArray());
    }
    KeyManagerFactory kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
    kmf.init(keyStore, SENHA.toCharArray());
    SSLContext ctx = SSLContext.getInstance("TLS");
    ctx.init(kmf.getKeyManagers(), null, null);

    HttpsServer s = HttpsServer.create(new InetSocketAddress("localhost", 0), 0);
    s.setHttpsConfigurator(new HttpsConfigurator(ctx));
    RecordingHttpsServer r = new RecordingHttpsServer(s, ks);
    s.createContext("/", r::atender);
    s.start();
    return r;
  }

  private static void gerarKeystore(Path destino) throws IOException, InterruptedException {
    String keytool = Path.of(System.getProperty("java.home"), "bin", "keytool").toString();
    Process p =
        new ProcessBuilder(
                keytool,
                "-genkeypair",
                "-alias",
                "servidor",
                "-keyalg",
                "RSA",
                "-keysize",
                "2048",
                "-storetype",
                "PKCS12",
                "-keystore",
                destino.toString(),
                "-storepass",
                SENHA,
                "-keypass",
                SENHA,
                "-dname",
                "CN=localhost",
                "-ext",
                "SAN=dns:localhost,ip:127.0.0.1",
                "-validity",
                "2")
            .redirectErrorStream(true)
            .start();
    p.getInputStream().readAllBytes();
    if (p.waitFor() != 0 || !Files.exists(destino)) {
      throw new IOException("keytool não gerou o certificado de teste");
    }
  }

  private void atender(HttpExchange ex) throws IOException {
    Map<String, String> headers = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
    ex.getRequestHeaders().forEach((k, v) -> headers.put(k, String.join(",", v)));
    String corpo = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.ISO_8859_1);
    Requisicao req =
        new Requisicao(ex.getRequestMethod(), ex.getRequestURI().toString(), headers, corpo);
    requisicoes.add(req);

    Resposta resp;
    synchronized (roteiro) {
      resp = roteiro.poll();
    }
    if (resp == null && padrao != null) {
      resp = padrao.apply(req);
    }
    if (resp == null) {
      resp = Resposta.de(500, "sem roteiro para " + req.metodo());
    }
    byte[] bytes = resp.corpo().getBytes(StandardCharsets.ISO_8859_1);
    resp.headers().forEach((k, v) -> ex.getResponseHeaders().add(k, v));
    ex.sendResponseHeaders(resp.status(), bytes.length == 0 ? -1 : bytes.length);
    if (bytes.length > 0) {
      ex.getResponseBody().write(bytes);
    }
    ex.close();
  }

  public RecordingHttpsServer enfileirar(Resposta... respostas) {
    synchronized (roteiro) {
      roteiro.addAll(List.of(respostas));
    }
    return this;
  }

  public RecordingHttpsServer padrao(Function<Requisicao, Resposta> f) {
    this.padrao = f;
    return this;
  }

  /** Esquece requisições, roteiro e resposta padrão (o servidor e o certificado são mantidos). */
  public void limpar() {
    synchronized (roteiro) {
      roteiro.clear();
    }
    requisicoes.clear();
    padrao = null;
  }

  public List<Requisicao> requisicoes() {
    return List.copyOf(requisicoes);
  }

  public int porta() {
    return servidor.getAddress().getPort();
  }

  /** Endpoint sem barra final, como o {@code r2.endpoint} real. */
  public String endpoint() {
    return "https://localhost:" + porta();
  }

  /** Faz a JVM confiar no certificado deste servidor. Chame {@link #restaurarConfiancaPadrao()}. */
  public void confiarNoCertificado() {
    for (String p : PROPRIEDADES_TLS) {
      String atual = System.getProperty(p);
      if (atual != null) {
        propriedadesAnteriores.put(p, atual);
      }
    }
    System.setProperty("javax.net.ssl.trustStore", keystore.toString());
    System.setProperty("javax.net.ssl.trustStorePassword", SENHA);
    System.setProperty("javax.net.ssl.trustStoreType", "PKCS12");
  }

  public void restaurarConfiancaPadrao() {
    for (String p : PROPRIEDADES_TLS) {
      String antes = propriedadesAnteriores.get(p);
      if (antes == null) {
        System.clearProperty(p);
      } else {
        System.setProperty(p, antes);
      }
    }
  }

  @Override
  public void close() {
    servidor.stop(0);
    restaurarConfiancaPadrao();
  }
}
