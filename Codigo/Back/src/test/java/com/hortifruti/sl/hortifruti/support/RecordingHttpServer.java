package com.hortifruti.sl.hortifruti.support;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.TreeMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Function;

/**
 * Servidor HTTP local (loopback, porta efêmera) para testes de integração com bibliotecas clientes,
 * sem rede externa nem credenciais reais. Registra cada requisição recebida e responde conforme um
 * roteiro: respostas enfileiradas com {@link #enfileirar(Resposta...)} são consumidas na ordem; se
 * o roteiro acabar, usa o {@link #padrao(Function)} (se definido) ou responde 500.
 */
public final class RecordingHttpServer implements AutoCloseable {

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
    public static Resposta json(int status, String corpo) {
      return new Resposta(status, Map.of("Content-Type", "application/json"), corpo);
    }

    public static Resposta status(int status) {
      return new Resposta(status, Map.of(), "");
    }

    public static Resposta comHeader(int status, String nome, String valor) {
      return new Resposta(status, Map.of(nome, valor), "");
    }
  }

  private final HttpServer servidor;
  private final Queue<Resposta> roteiro = new ArrayDeque<>();
  private final List<Requisicao> requisicoes = new CopyOnWriteArrayList<>();
  private volatile Function<Requisicao, Resposta> padrao;

  private RecordingHttpServer(HttpServer servidor) {
    this.servidor = servidor;
  }

  public static RecordingHttpServer iniciar() throws IOException {
    HttpServer s = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
    RecordingHttpServer r = new RecordingHttpServer(s);
    s.createContext("/", ex -> r.atender(ex));
    s.start();
    return r;
  }

  private void atender(com.sun.net.httpserver.HttpExchange ex) throws IOException {
    Map<String, String> headers = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
    ex.getRequestHeaders().forEach((k, v) -> headers.put(k, String.join(",", v)));
    byte[] bruto = ex.getRequestBody().readAllBytes();
    // O cliente Google comprime o corpo JSON com gzip; devolve-se o texto já descomprimido.
    if ("gzip".equalsIgnoreCase(headers.get("Content-Encoding")) && bruto.length > 0) {
      try (var in = new java.util.zip.GZIPInputStream(new java.io.ByteArrayInputStream(bruto))) {
        bruto = in.readAllBytes();
      }
    }
    String corpo = new String(bruto, StandardCharsets.UTF_8);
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
      resp = Resposta.json(500, "{\"erro\":\"sem roteiro para " + req.metodo() + "\"}");
    }
    byte[] bytes = resp.corpo().getBytes(StandardCharsets.UTF_8);
    resp.headers().forEach((k, v) -> ex.getResponseHeaders().add(k, v));
    ex.sendResponseHeaders(resp.status(), bytes.length == 0 ? -1 : bytes.length);
    if (bytes.length > 0) {
      ex.getResponseBody().write(bytes);
    }
    ex.close();
  }

  public RecordingHttpServer enfileirar(Resposta... respostas) {
    synchronized (roteiro) {
      roteiro.addAll(List.of(respostas));
    }
    return this;
  }

  public RecordingHttpServer padrao(Function<Requisicao, Resposta> f) {
    this.padrao = f;
    return this;
  }

  public List<Requisicao> requisicoes() {
    return List.copyOf(requisicoes);
  }

  public int porta() {
    return servidor.getAddress().getPort();
  }

  /** URL base, sempre terminada em {@code /}. */
  public String url() {
    return "http://localhost:" + porta() + "/";
  }

  @Override
  public void close() {
    servidor.stop(0);
  }
}
