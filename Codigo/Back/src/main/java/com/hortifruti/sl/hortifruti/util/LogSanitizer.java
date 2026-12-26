package com.hortifruti.sl.hortifruti.util;

/**
 * Neutraliza quebras de linha e caracteres de controle em valores que vão para o log, impedindo o
 * forjamento de linhas de log (CWE-117). Use em qualquer {@code String} que possa ter origem
 * externa: texto digitado pelo usuário, corpo/mensagem de resposta de API de terceiros, {@code
 * Exception#getMessage()}.
 */
public final class LogSanitizer {

  private LogSanitizer() {}

  /**
   * Troca CR, LF e demais caracteres de controle por {@code _}; {@code null} vira {@code "null"}.
   */
  public static String safe(Object value) {
    if (value == null) {
      return "null";
    }
    String text = value.toString();
    StringBuilder out = null;
    for (int i = 0; i < text.length(); i++) {
      char c = text.charAt(i);
      if (Character.isISOControl(c)) {
        if (out == null) {
          out = new StringBuilder(text);
        }
        out.setCharAt(i, '_');
      }
    }
    return out == null ? text : out.toString();
  }
}
