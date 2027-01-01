package com.hortifruti.sl.hortifruti.service.purchase.combinedscore;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.hortifruti.sl.hortifruti.model.purchase.CombinedScore;
import com.hortifruti.sl.hortifruti.model.purchase.Status;
import com.hortifruti.sl.hortifruti.repository.purchase.CombinedScoreRepository;
import java.math.BigDecimal;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

/** AUD-004: baixa de boleto por ID do agrupamento (não por yourNumber, que não é único). */
class CombinedScoreBilletCancellationByIdTest {

  CombinedScoreRepository repository = mock(CombinedScoreRepository.class);
  CombinedScoreService service;

  @BeforeEach
  void setUp() {
    service = mock(CombinedScoreService.class, org.mockito.Mockito.CALLS_REAL_METHODS);
    ReflectionTestUtils.setField(service, "combinedScoreRepository", repository);
  }

  private CombinedScore score(Long id) {
    CombinedScore cs =
        CombinedScore.builder().id(id).clientId(1L).totalValue(BigDecimal.TEN).build();
    cs.abrir();
    cs.registrarBoleto("NN-" + id, "SN-IGUAL");
    when(repository.findById(id)).thenReturn(Optional.of(cs));
    return cs;
  }

  @Test
  @DisplayName("Baixa só o agrupamento indicado: sem NF => CANCELADO e hasBillet=false")
  void baixaApenasOIndicado() {
    CombinedScore alvo = score(1L);

    assertThat(service.registerBilletCancellationById(1L)).isTrue();

    assertThat(alvo.isHasBillet()).isFalse();
    assertThat(alvo.getStatus()).isEqualTo(Status.CANCELADO);
    verify(repository).save(alvo);
    // nenhuma busca por yourNumber (era a causa de atingir outros agrupamentos)
    verify(repository, never()).findAllByYourNumber(any());
  }

  @Test
  @DisplayName("Com NF ativa => CANCELADO_BOLETO")
  void comNotaFicaCanceladoBoleto() {
    CombinedScore alvo = score(1L);
    alvo.registrarNota("ref");

    service.registerBilletCancellationById(1L);

    assertThat(alvo.getStatus()).isEqualTo(Status.CANCELADO_BOLETO);
  }

  @Test
  @DisplayName("Agrupamento PAGO nunca é rebaixado por uma baixa")
  void pagoNaoEhRebaixado() {
    CombinedScore pago = score(2L);
    pago.confirmarPagamento();

    assertThat(service.registerBilletCancellationById(2L)).isFalse();

    assertThat(pago.getStatus()).isEqualTo(Status.PAGO);
    assertThat(pago.isHasBillet()).isTrue();
    verify(repository, never()).save(any());
  }

  @Test
  @DisplayName("Idempotente: repetir a baixa não muda nada nem salva de novo")
  void idempotente() {
    CombinedScore alvo = score(1L);
    service.registerBilletCancellationById(1L);

    assertThat(service.registerBilletCancellationById(1L)).isFalse();

    verify(repository, org.mockito.Mockito.times(1)).save(alvo);
  }
}
