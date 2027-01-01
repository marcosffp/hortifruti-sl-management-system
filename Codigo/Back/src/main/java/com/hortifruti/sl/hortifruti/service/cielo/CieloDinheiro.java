package com.hortifruti.sl.hortifruti.service.cielo;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.regex.Pattern;

/**
 * Conversões de dinheiro SEM ponto flutuante: tudo é {@code long} em centavos. O único cálculo com
 * divisão do módulo (estimativa de taxa e percentual) usa {@link BigDecimal}.
 */
public final class CieloDinheiro {

  /** Com separador de milhar: "1.051,04", "-1,02", "12.253,95". */
  private static final Pattern COM_MILHAR = Pattern.compile("-?\\d{1,3}(\\.\\d{3})+(,\\d{1,2})?");

  /** Sem separador de milhar: "28,19", "0,00", "28", "1051,04". */
  private static final Pattern SEM_MILHAR = Pattern.compile("-?\\d+(,\\d{1,2})?");

  private CieloDinheiro() {}

  /**
   * Converte "1.051,04" em 105104. Retorna {@code null} para vazio ou {@code \N} (valor nulo da
   * Cielo). Lança {@link IllegalArgumentException} para qualquer outro texto que não seja dinheiro.
   */
  public static Long parseCentavos(String texto) {
    if (texto == null) {
      return null;
    }
    String t = texto.trim();
    if (t.isEmpty() || t.equals("\\N")) {
      return null;
    }
    if (!COM_MILHAR.matcher(t).matches() && !SEM_MILHAR.matcher(t).matches()) {
      throw new IllegalArgumentException("Valor monetário inválido");
    }
    BigDecimal valor = new BigDecimal(t.replace(".", "").replace(',', '.'));
    return valor.movePointRight(2).setScale(0, RoundingMode.UNNECESSARY).longValueExact();
  }

  /** "R$ 1.234,56" (negativos: "−R$ 1,00"). */
  public static String formatar(long centavos) {
    return (centavos < 0 ? "−" : "") + "R$ " + semSimbolo(Math.abs(centavos));
  }

  /** "1.234,56" — para tabelas, onde o cabeçalho já informa a moeda. */
  public static String semSimbolo(long centavos) {
    long abs = Math.abs(centavos);
    String inteiro = String.valueOf(abs / 100);
    StringBuilder sb = new StringBuilder();
    for (int i = 0; i < inteiro.length(); i++) {
      if (i > 0 && (inteiro.length() - i) % 3 == 0) {
        sb.append('.');
      }
      sb.append(inteiro.charAt(i));
    }
    return (centavos < 0 ? "-" : "") + sb + "," + String.format("%02d", abs % 100);
  }

  /** {@code parte ÷ total × 100} com duas casas, meia para cima, em {@link BigDecimal}. */
  public static BigDecimal percentual(long parte, long total) {
    if (total == 0) {
      return BigDecimal.ZERO.setScale(2);
    }
    return BigDecimal.valueOf(parte)
        .multiply(BigDecimal.valueOf(100))
        .divide(BigDecimal.valueOf(total), 2, RoundingMode.HALF_UP);
  }
}
