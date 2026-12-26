package com.hortifruti.sl.hortifruti.util;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/**
 * Impressão digital (SHA-256 em hexadecimal) de uma requisição, usada para detectar a reutilização
 * de uma chave de idempotência com um conteúdo DIFERENTE do original. Cada parte é prefixada pelo
 * tamanho, então {@code ("ab","c")} e {@code ("a","bc")} não colidem.
 */
public final class Fingerprint {

  private Fingerprint() {}

  public static String of(Object... parts) {
    MessageDigest digest = sha256();
    for (Object part : parts) {
      byte[] bytes = String.valueOf(part).getBytes(StandardCharsets.UTF_8);
      digest.update((bytes.length + ":").getBytes(StandardCharsets.UTF_8));
      digest.update(bytes);
      digest.update((byte) ';');
    }
    return HexFormat.of().formatHex(digest.digest());
  }

  public static String ofBytes(byte[] content) {
    return HexFormat.of().formatHex(sha256().digest(content));
  }

  private static MessageDigest sha256() {
    try {
      return MessageDigest.getInstance("SHA-256");
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException("SHA-256 indisponível na JVM", e);
    }
  }
}
