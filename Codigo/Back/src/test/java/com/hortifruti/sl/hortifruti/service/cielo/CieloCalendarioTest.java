package com.hortifruti.sl.hortifruti.service.cielo;

import static org.assertj.core.api.Assertions.assertThat;

import com.hortifruti.sl.hortifruti.model.cielo.CieloFormaCategoria;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;

/** Regras de data validadas contra os exemplos reais da seção 7.7b. */
class CieloCalendarioTest {

  private final CieloCalendario cal = new CieloCalendario("");

  private static LocalDate d(int dia, int mes) {
    return LocalDate.of(2026, mes, dia);
  }

  @Test
  void creditoAVistaPagaNaSegundaSeguinteADaQuintaDaJanela() {
    // dom 06 a qui 10/12 -> seg 14/12
    for (int dia = 6; dia <= 10; dia++) {
      assertThat(cal.estimarPagamento(CieloFormaCategoria.CREDITO_A_VISTA, d(dia, 12)))
          .contains(d(14, 12));
    }
    // sex 11 e sáb 12/12 -> seg 21/12
    assertThat(cal.estimarPagamento(CieloFormaCategoria.CREDITO_A_VISTA, d(11, 12)))
        .contains(d(21, 12));
    assertThat(cal.estimarPagamento(CieloFormaCategoria.CREDITO_A_VISTA, d(12, 12)))
        .contains(d(21, 12));
    // domingo 13/12 (hoje do exemplo) -> seg 21/12
    assertThat(cal.estimarPagamento(CieloFormaCategoria.CREDITO_A_VISTA, d(13, 12)))
        .contains(d(21, 12));
  }

  @Test
  void valePagaEm15DiasCorridosOuProximoDiaUtil() {
    assertThat(cal.estimarPagamento(CieloFormaCategoria.VALE, d(6, 12))).contains(d(21, 12));
    assertThat(cal.estimarPagamento(CieloFormaCategoria.VALE, d(7, 12))).contains(d(22, 12));
    assertThat(cal.estimarPagamento(CieloFormaCategoria.VALE, d(8, 12))).contains(d(23, 12));
    assertThat(cal.estimarPagamento(CieloFormaCategoria.VALE, d(11, 12)))
        .contains(d(28, 12)); // 26/12 sáb
    assertThat(cal.estimarPagamento(CieloFormaCategoria.VALE, d(12, 12)))
        .contains(d(28, 12)); // 27/12 dom
    assertThat(cal.estimarPagamento(CieloFormaCategoria.VALE, d(13, 12))).contains(d(28, 12));
  }

  @Test
  void debitoPagaNoProximoDiaUtil() {
    assertThat(cal.estimarPagamento(CieloFormaCategoria.DEBITO_A_VISTA, d(12, 12)))
        .contains(d(14, 12));
    assertThat(cal.estimarPagamento(CieloFormaCategoria.DEBITO_A_VISTA, d(10, 12)))
        .contains(d(11, 12));
    assertThat(cal.estimarPagamento(CieloFormaCategoria.DEBITO_A_VISTA, d(8, 12)))
        .contains(d(9, 12));
    assertThat(cal.estimarPagamento(CieloFormaCategoria.DEBITO_A_VISTA, d(13, 12)))
        .contains(d(14, 12));
  }

  @Test
  void pixCaiNoMesmoDia() {
    assertThat(cal.estimarPagamento(CieloFormaCategoria.PIX, d(13, 12))).contains(d(13, 12));
  }

  @Test
  void formasSemRegraNaoTemEstimativa() {
    assertThat(cal.estimarPagamento(CieloFormaCategoria.CREDITO_PRE_PAGO, d(13, 12))).isEmpty();
    assertThat(cal.estimarPagamento(CieloFormaCategoria.OUTRA, d(13, 12))).isEmpty();
  }

  @Test
  void feriadoNacionalPulaParaOProximoDiaUtil() {
    // 24/12/2026 é quinta; 25/12 (Natal, sexta) é feriado -> débito de 24/12 cai na segunda 28/12
    assertThat(cal.estimarPagamento(CieloFormaCategoria.DEBITO_A_VISTA, d(24, 12)))
        .contains(d(28, 12));
    // Sexta-feira Santa 2026 = 03/04
    assertThat(cal.ehFeriado(LocalDate.of(2026, 4, 3))).isTrue();
  }

  @Test
  void feriadosExtrasPorConfiguracao() {
    CieloCalendario comExtra = new CieloCalendario("2026-12-11");
    assertThat(comExtra.estimarPagamento(CieloFormaCategoria.DEBITO_A_VISTA, d(10, 12)))
        .contains(d(14, 12));
  }
}
