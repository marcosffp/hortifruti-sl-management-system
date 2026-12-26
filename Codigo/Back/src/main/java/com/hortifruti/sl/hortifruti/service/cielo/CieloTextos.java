package com.hortifruti.sl.hortifruti.service.cielo;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.TreeSet;

/** Textos prontos exibidos na tela (seção 7.12). */
public final class CieloTextos {

  private static final DateTimeFormatter DD = DateTimeFormatter.ofPattern("dd");
  private static final DateTimeFormatter DD_MM = DateTimeFormatter.ofPattern("dd/MM");
  private static final DateTimeFormatter DD_MM_AAAA = DateTimeFormatter.ofPattern("dd/MM/yyyy");

  private CieloTextos() {}

  /**
   * "134 vendas, de 06 a 10/12". 1 dia: "de 12/12" (ou "de hoje 13/12"); 2 dias: "de 11 e 12/12";
   * 3+ consecutivos: "de 06 a 10/12"; 3+ salteados: "de 06, 08 e 10/12". Meses diferentes repetem o
   * mês em cada ponta; cruzando o ano, mostra o ano.
   */
  public static String vendasTexto(int qtd, Collection<LocalDate> diasVenda, LocalDate hoje) {
    String prefixo = qtd == 1 ? "1 venda" : qtd + " vendas";
    List<LocalDate> dias = new ArrayList<>(new TreeSet<>(diasVenda));
    if (dias.isEmpty()) {
      return prefixo;
    }
    return prefixo + ", de " + descreverDias(dias, hoje);
  }

  static String descreverDias(List<LocalDate> dias, LocalDate hoje) {
    LocalDate primeiro = dias.get(0);
    LocalDate ultimo = dias.get(dias.size() - 1);
    boolean cruzaAno = primeiro.getYear() != ultimo.getYear();
    boolean mesmoMes = !cruzaAno && primeiro.getMonth() == ultimo.getMonth();
    DateTimeFormatter completo = cruzaAno ? DD_MM_AAAA : DD_MM;

    if (dias.size() == 1) {
      return primeiro.equals(hoje) ? "hoje " + primeiro.format(DD_MM) : primeiro.format(completo);
    }

    boolean consecutivos = true;
    for (int i = 1; i < dias.size(); i++) {
      if (!dias.get(i - 1).plusDays(1).equals(dias.get(i))) {
        consecutivos = false;
      }
    }

    if (dias.size() >= 3 && consecutivos) {
      return mesmoMes
          ? primeiro.format(DD) + " a " + ultimo.format(DD_MM)
          : primeiro.format(completo) + " a " + ultimo.format(completo);
    }

    // 2 dias, ou 3+ salteados: lista "a, b e c".
    List<String> partes = new ArrayList<>();
    for (int i = 0; i < dias.size(); i++) {
      boolean ehUltimo = i == dias.size() - 1;
      partes.add(mesmoMes && !ehUltimo ? dias.get(i).format(DD) : dias.get(i).format(completo));
    }
    String ultimaParte = partes.remove(partes.size() - 1);
    return String.join(", ", partes) + " e " + ultimaParte;
  }
}
