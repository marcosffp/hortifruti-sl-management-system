package com.hortifruti.sl.hortifruti.service.cielo;

import com.hortifruti.sl.hortifruti.model.cielo.CieloFormaCategoria;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Regras de dia útil e de data estimada de pagamento (7.7b), concentradas AQUI para ajuste fácil.
 *
 * <p>PENDENTE (seção 15): as regras de prazo foram deduzidas de uma semana de dados reais, não de
 * documentação/contrato da Cielo — confirmar. Elas só valem para a ESTIMATIVA das vendas do
 * relatório de hoje; vendas do histórico usam sempre a data informada pela Cielo (D5).
 *
 * <p>Feriados: calcula os nacionais (fixos + Sexta-feira Santa). Datas extras (ex.: feriado novo ou
 * ponto facultativo bancário) entram por {@code cielo.feriados-extras} (yyyy-MM-dd separadas por
 * vírgula).
 */
@Slf4j
@Component
public class CieloCalendario {

  /** Prazo do vale (Multibenefícios): dias corridos após a venda. */
  static final int PRAZO_VALE_DIAS = 15;

  /**
   * Crédito à vista: paga na segunda seguinte à quinta da janela sexta-quinta (quinta + 4 dias).
   */
  static final int CREDITO_DIAS_APOS_QUINTA = 4;

  private final Set<LocalDate> feriadosExtras = new HashSet<>();

  public CieloCalendario(@Value("${cielo.feriados-extras:}") String feriadosExtras) {
    for (String s : feriadosExtras.split(",")) {
      if (!s.isBlank()) {
        this.feriadosExtras.add(LocalDate.parse(s.trim()));
      }
    }
  }

  public boolean ehDiaUtil(LocalDate data) {
    DayOfWeek d = data.getDayOfWeek();
    return d != DayOfWeek.SATURDAY && d != DayOfWeek.SUNDAY && !ehFeriado(data);
  }

  public boolean ehFeriado(LocalDate data) {
    return feriadosExtras.contains(data) || feriadosNacionais(data.getYear()).contains(data);
  }

  /** Primeiro dia útil estritamente depois de {@code data}. */
  public LocalDate proximoDiaUtilApos(LocalDate data) {
    LocalDate d = data.plusDays(1);
    while (!ehDiaUtil(d)) {
      d = d.plusDays(1);
    }
    return d;
  }

  /** {@code data} se já é dia útil; senão o próximo. */
  public LocalDate mesmoOuProximoDiaUtil(LocalDate data) {
    return ehDiaUtil(data) ? data : proximoDiaUtilApos(data);
  }

  /** Vazio quando não há regra para a forma (a venda fica "sem estimativa"). */
  public Optional<LocalDate> estimarPagamento(CieloFormaCategoria forma, LocalDate dataVenda) {
    return switch (forma) {
      case PIX -> Optional.of(dataVenda);
      case DEBITO_A_VISTA -> Optional.of(proximoDiaUtilApos(dataVenda));
      case CREDITO_A_VISTA ->
          Optional.of(
              dataVenda
                  .with(TemporalAdjusters.nextOrSame(DayOfWeek.THURSDAY))
                  .plusDays(CREDITO_DIAS_APOS_QUINTA));
      case VALE -> Optional.of(mesmoOuProximoDiaUtil(dataVenda.plusDays(PRAZO_VALE_DIAS)));
      default -> Optional.empty();
    };
  }

  public static boolean temRegraDePagamento(CieloFormaCategoria forma) {
    return switch (forma) {
      case PIX, DEBITO_A_VISTA, CREDITO_A_VISTA, VALE -> true;
      default -> false;
    };
  }

  static Set<LocalDate> feriadosNacionais(int ano) {
    Set<LocalDate> f = new HashSet<>();
    f.add(LocalDate.of(ano, 1, 1)); // Confraternização Universal
    f.add(LocalDate.of(ano, 4, 21)); // Tiradentes
    f.add(LocalDate.of(ano, 5, 1)); // Dia do Trabalho
    f.add(LocalDate.of(ano, 9, 7)); // Independência
    f.add(LocalDate.of(ano, 10, 12)); // Nossa Senhora Aparecida
    f.add(LocalDate.of(ano, 11, 2)); // Finados
    f.add(LocalDate.of(ano, 11, 15)); // Proclamação da República
    f.add(LocalDate.of(ano, 11, 20)); // Consciência Negra (nacional desde 2024)
    f.add(LocalDate.of(ano, 12, 25)); // Natal
    f.add(pascoa(ano).minusDays(2)); // Sexta-feira Santa
    return f;
  }

  /** Domingo de Páscoa (algoritmo de Meeus/Jones/Butcher). */
  static LocalDate pascoa(int ano) {
    int a = ano % 19;
    int b = ano / 100;
    int c = ano % 100;
    int d = b / 4;
    int e = b % 4;
    int f = (b + 8) / 25;
    int g = (b - f + 1) / 3;
    int h = (19 * a + b - d - g + 15) % 30;
    int i = c / 4;
    int k = c % 4;
    int l = (32 + 2 * e + 2 * i - h - k) % 7;
    int m = (a + 11 * h + 22 * l) / 451;
    int mes = (h + l - 7 * m + 114) / 31;
    int dia = ((h + l - 7 * m + 114) % 31) + 1;
    return LocalDate.of(ano, mes, dia);
  }
}
