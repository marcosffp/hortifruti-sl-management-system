package com.hortifruti.sl.hortifruti.config.auth;

import com.hortifruti.sl.hortifruti.config.RequestIdFilter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Corpo de erro das respostas produzidas DENTRO da cadeia de segurança (filtros, entry point e
 * access-denied handler), onde o {@code GlobalExceptionHandler} não alcança. Segue o mesmo contrato
 * dele — {@code {error, message, timestamp, requestId}} — para que o cliente tenha um único formato
 * de erro.
 *
 * <p>Compatibilidade: antes desta classe os filtros devolviam {@code {"erro": ...}} (e {@code
 * "mensagem"} na troca de senha obrigatória), sem {@code Content-Type}. Esses campos legados são
 * mantidos, com o mesmo valor de antes, via {@code legacy}; saem quando nenhum consumidor os ler. O
 * frontend lido (authService, fetchInterceptor, AuthContext) só decide por status HTTP e lê {@code
 * message || erro}.
 *
 * <p>Os textos são sempre constantes do chamador: nunca recebem mensagem de exceção nem dado da
 * requisição, então nada interno vaza. O escape de JSON existe só por correção formal.
 */
final class SecurityErrorResponses {

  private SecurityErrorResponses() {}

  static void write(
      HttpServletRequest request,
      HttpServletResponse response,
      int status,
      String error,
      String message,
      Map<String, String> legacy)
      throws IOException {
    Map<String, String> body = new LinkedHashMap<>();
    body.put("error", error);
    body.put("message", message);
    body.put("timestamp", Instant.now().toString());
    if (request.getAttribute(RequestIdFilter.REQUEST_ATTRIBUTE) instanceof String requestId) {
      body.put("requestId", requestId);
    }
    body.putAll(legacy);

    response.setStatus(status);
    response.setContentType("application/json");
    response.setCharacterEncoding(StandardCharsets.UTF_8.name());
    response.getWriter().write(toJson(body));
  }

  static void write(
      HttpServletRequest request,
      HttpServletResponse response,
      int status,
      String error,
      String message)
      throws IOException {
    write(request, response, status, error, message, Map.of());
  }

  private static String toJson(Map<String, String> body) {
    StringBuilder json = new StringBuilder("{");
    boolean first = true;
    for (Map.Entry<String, String> entry : body.entrySet()) {
      if (!first) {
        json.append(',');
      }
      first = false;
      json.append('"').append(escape(entry.getKey())).append("\":\"");
      json.append(escape(entry.getValue())).append('"');
    }
    return json.append('}').toString();
  }

  private static String escape(String value) {
    StringBuilder out = new StringBuilder(value.length() + 8);
    for (int i = 0; i < value.length(); i++) {
      char c = value.charAt(i);
      switch (c) {
        case '"' -> out.append("\\\"");
        case '\\' -> out.append("\\\\");
        case '\n' -> out.append("\\n");
        case '\r' -> out.append("\\r");
        case '\t' -> out.append("\\t");
        default -> {
          if (c < 0x20) {
            out.append(String.format("\\u%04x", (int) c));
          } else {
            out.append(c);
          }
        }
      }
    }
    return out.toString();
  }
}
