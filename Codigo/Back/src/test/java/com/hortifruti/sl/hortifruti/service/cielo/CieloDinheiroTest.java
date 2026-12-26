package com.hortifruti.sl.hortifruti.service.cielo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class CieloDinheiroTest {

  @Test
  void converteParaCentavosSemFloat() {
    assertThat(CieloDinheiro.parseCentavos("1.051,04")).isEqualTo(105104L);
    assertThat(CieloDinheiro.parseCentavos("28,19")).isEqualTo(2819L);
    assertThat(CieloDinheiro.parseCentavos("-1,02")).isEqualTo(-102L);
    assertThat(CieloDinheiro.parseCentavos("0,00")).isZero();
    assertThat(CieloDinheiro.parseCentavos("12253,95")).isEqualTo(1225395L);
    assertThat(CieloDinheiro.parseCentavos("28")).isEqualTo(2800L);
    assertThat(CieloDinheiro.parseCentavos("1.234.567,89")).isEqualTo(123456789L);
  }

  @Test
  void vazioENuloDaCieloViramNulo() {
    assertThat(CieloDinheiro.parseCentavos("")).isNull();
    assertThat(CieloDinheiro.parseCentavos("   ")).isNull();
    assertThat(CieloDinheiro.parseCentavos("\\N")).isNull();
    assertThat(CieloDinheiro.parseCentavos(null)).isNull();
  }

  @Test
  void rejeitaTextoQueNaoEDinheiro() {
    assertThatThrownBy(() -> CieloDinheiro.parseCentavos("abc"))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> CieloDinheiro.parseCentavos("1051.04"))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> CieloDinheiro.parseCentavos("1,234"))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void formataComMilharEVirgula() {
    assertThat(CieloDinheiro.formatar(1558126)).isEqualTo("R$ 15.581,26");
    assertThat(CieloDinheiro.formatar(0)).isEqualTo("R$ 0,00");
    assertThat(CieloDinheiro.formatar(-44017)).isEqualTo("−R$ 440,17");
    assertThat(CieloDinheiro.semSimbolo(-20519)).isEqualTo("-205,19");
  }

  @Test
  void percentualComDuasCasas() {
    assertThat(CieloDinheiro.percentual(44017, 1558126)).hasToString("2.82");
    assertThat(CieloDinheiro.percentual(0, 0)).hasToString("0.00");
  }
}
