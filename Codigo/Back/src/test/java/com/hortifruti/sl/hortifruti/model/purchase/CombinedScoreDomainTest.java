package com.hortifruti.sl.hortifruti.model.purchase;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;

class CombinedScoreDomainTest {

  private CombinedScore novo() {
    CombinedScore score = CombinedScore.builder().clientId(1L).totalValue(BigDecimal.TEN).build();
    score.abrir();
    return score;
  }

  @SuppressWarnings("unchecked")
  private List<CombinedScoreStatusChanged> eventos(CombinedScore score) throws Exception {
    Method m = score.getClass().getSuperclass().getDeclaredMethod("domainEvents");
    m.setAccessible(true);
    return ((java.util.Collection<Object>) m.invoke(score))
        .stream().map(CombinedScoreStatusChanged.class::cast).toList();
  }

  @Test
  void abrirCriaPendenteSemDocumentos() throws Exception {
    CombinedScore score = novo();

    assertThat(score.getStatus()).isEqualTo(Status.PENDENTE);
    assertThat(score.isHasBillet()).isFalse();
    assertThat(score.isHasInvoice()).isFalse();
    assertThat(eventos(score))
        .singleElement()
        .satisfies(
            e -> {
              assertThat(e.from()).isNull();
              assertThat(e.to()).isEqualTo(Status.PENDENTE);
            });
  }

  @Test
  void cancelarBoletoComNotaMantemNotaECancelaSoOBoleto() {
    CombinedScore score = novo();
    score.registrarBoleto("123", "456");
    score.registrarNota("ref");

    score.registrarCancelamentoDoBoleto();

    assertThat(score.getStatus()).isEqualTo(Status.CANCELADO_BOLETO);
    assertThat(score.isHasBillet()).isFalse();
    assertThat(score.isHasInvoice()).isTrue();
  }

  @Test
  void cancelarBoletoSemNotaCancelaOAgrupamento() {
    CombinedScore score = novo();
    score.registrarBoleto("123", "456");

    score.registrarCancelamentoDoBoleto();

    assertThat(score.getStatus()).isEqualTo(Status.CANCELADO);
    assertThat(score.isHasBillet()).isFalse();
  }

  @Test
  void cancelarNotaComBoletoMantemBoleto() {
    CombinedScore score = novo();
    score.registrarBoleto("123", "456");
    score.registrarNota("ref");

    score.registrarCancelamentoDaNota();

    assertThat(score.getStatus()).isEqualTo(Status.CANCELADO_NOTA_FISCAL);
    assertThat(score.isHasInvoice()).isFalse();
    assertThat(score.isHasBillet()).isTrue();
  }

  @Test
  void notaRejeitadaLimpaRefMasNaoMudaStatus() throws Exception {
    CombinedScore score = novo();
    score.registrarNota("ref");

    score.descartarNotaRejeitada();

    assertThat(score.isHasInvoice()).isFalse();
    assertThat(score.getInvoiceRef()).isNull();
    assertThat(score.getStatus()).isEqualTo(Status.PENDENTE);
    assertThat(eventos(score)).hasSize(1);
  }

  @Test
  void reconciliacaoCanceladoBoletoZeraFlagDoBoleto() {
    CombinedScore score = novo();
    score.registrarBoleto("123", "456");

    score.aplicarStatus(Status.CANCELADO_BOLETO, "Reconciliação");

    assertThat(score.isHasBillet()).isFalse();
    assertThat(score.getStatus()).isEqualTo(Status.CANCELADO_BOLETO);
  }

  @Test
  void statusIgualNaoGeraEvento() throws Exception {
    CombinedScore score = novo();

    score.aplicarStatus(Status.PENDENTE, "mesmo status");

    assertThat(eventos(score)).hasSize(1);
  }

  @Test
  void cadaTransicaoGeraUmEvento() throws Exception {
    CombinedScore score = novo();
    score.confirmarPagamento();

    assertThat(eventos(score))
        .extracting(CombinedScoreStatusChanged::to)
        .containsExactly(Status.PENDENTE, Status.PAGO);
  }
}
