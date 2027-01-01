package com.hortifruti.sl.hortifruti.service.cielo;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

class CieloTextosTest {

  private static final LocalDate HOJE = LocalDate.of(2026, 12, 13);

  private static String t(int n, LocalDate... dias) {
    return CieloTextos.vendasTexto(n, List.of(dias), HOJE);
  }

  @Test
  void umDia() {
    assertThat(t(3, LocalDate.of(2026, 12, 12))).isEqualTo("3 vendas, de 12/12");
    assertThat(t(1, LocalDate.of(2026, 12, 12))).isEqualTo("1 venda, de 12/12");
  }

  @Test
  void diaDeHoje() {
    assertThat(t(56, HOJE)).isEqualTo("56 vendas, de hoje 13/12");
  }

  @Test
  void doisDias() {
    assertThat(t(65, LocalDate.of(2026, 12, 11), LocalDate.of(2026, 12, 12)))
        .isEqualTo("65 vendas, de 11 e 12/12");
  }

  @Test
  void tresOuMaisConsecutivos() {
    List<LocalDate> dias =
        LocalDate.of(2026, 12, 6).datesUntil(LocalDate.of(2026, 12, 11)).toList();
    assertThat(CieloTextos.vendasTexto(134, dias, HOJE)).isEqualTo("134 vendas, de 06 a 10/12");
  }

  @Test
  void tresOuMaisSalteados() {
    assertThat(
            t(9, LocalDate.of(2026, 12, 6), LocalDate.of(2026, 12, 8), LocalDate.of(2026, 12, 10)))
        .isEqualTo("9 vendas, de 06, 08 e 10/12");
  }

  @Test
  void mesesDiferentesRepetemOMes() {
    List<LocalDate> dias =
        LocalDate.of(2026, 11, 28).datesUntil(LocalDate.of(2026, 12, 3)).toList();
    assertThat(CieloTextos.vendasTexto(10, dias, HOJE)).isEqualTo("10 vendas, de 28/11 a 02/12");
  }

  @Test
  void cruzandoOAnoMostraOAno() {
    List<LocalDate> dias = LocalDate.of(2026, 12, 30).datesUntil(LocalDate.of(2027, 1, 3)).toList();
    assertThat(CieloTextos.vendasTexto(10, dias, HOJE))
        .isEqualTo("10 vendas, de 30/12/2026 a 02/01/2027");
  }
}
