package com.hortifruti.sl.hortifruti.support;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Compara a saída exata de um serializador com o arquivo golden versionado em {@code
 * src/test/resources/golden}. Para regravar (somente com autorização, nunca para aceitar
 * regressão): {@code -Dgolden.record=<diretório>}.
 */
public final class GoldenSupport {
  private GoldenSupport() {}

  public static void check(String name, String actual) throws Exception {
    String record = System.getProperty("golden.record");
    if (record != null) {
      Path f = Path.of(record, name + ".golden");
      Files.createDirectories(f.getParent());
      Files.writeString(f, actual, StandardCharsets.UTF_8);
      return;
    }
    try (InputStream in = GoldenSupport.class.getResourceAsStream("/golden/" + name + ".golden")) {
      if (in == null) {
        throw new AssertionError("golden ausente: " + name);
      }
      assertEquals(new String(in.readAllBytes(), StandardCharsets.UTF_8), actual, "golden " + name);
    }
  }
}
