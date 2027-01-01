package com.hortifruti.sl.hortifruti.support;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Servidor loopback que responde 200 com BYTES arbitrários (o {@link RecordingHttpServer} só envia
 * texto UTF-8), para testar downloads binários e arquivos grandes sem rede externa.
 */
public final class RawBytesServer implements AutoCloseable {

  private final HttpServer servidor;
  private final AtomicReference<String> accept = new AtomicReference<>();

  public RawBytesServer(byte[] corpo, String contentType) throws IOException {
    servidor = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
    servidor.createContext(
        "/",
        ex -> {
          accept.set(ex.getRequestHeaders().getFirst("Accept"));
          ex.getRequestBody().readAllBytes();
          ex.getResponseHeaders().add("Content-Type", contentType);
          ex.sendResponseHeaders(200, corpo.length);
          ex.getResponseBody().write(corpo);
          ex.close();
        });
    servidor.start();
  }

  public int porta() {
    return servidor.getAddress().getPort();
  }

  public String accept() {
    return accept.get();
  }

  @Override
  public void close() {
    servidor.stop(0);
  }
}
