package com.hortifruti.sl.hortifruti.service.billet;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.hortifruti.sl.hortifruti.dto.billet.BilletResponse;
import com.hortifruti.sl.hortifruti.exception.billet.BilletException;
import com.hortifruti.sl.hortifruti.exception.purchase.CombinedScoreException;
import com.hortifruti.sl.hortifruti.model.operation.ExternalOperation;
import com.hortifruti.sl.hortifruti.model.operation.ExternalOperationType;
import com.hortifruti.sl.hortifruti.model.purchase.CombinedScore;
import com.hortifruti.sl.hortifruti.service.operation.ExternalOperationService;
import com.hortifruti.sl.hortifruti.service.purchase.combinedscore.CombinedScoreService;
import java.math.BigDecimal;
import java.time.LocalDate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

/** Conciliação de boleto: só CONSULTA o Sicoob por seuNumero; nunca reemite. */
class BilletIssueReconcilerTest {

  private static final long OP_ID = 9L;

  BilletQuery query = mock(BilletQuery.class);
  BilletService billetService = mock(BilletService.class);
  CombinedScoreService scores = mock(CombinedScoreService.class);
  ExternalOperationService operations = mock(ExternalOperationService.class);
  BilletIssueReconciler reconciler;
  CombinedScore score;
  ExternalOperation op;

  @BeforeEach
  void setUp() {
    reconciler = new BilletIssueReconciler(query, billetService, scores, operations);
    score =
        CombinedScore.builder()
            .id(1L)
            .clientId(10L)
            .totalValue(BigDecimal.TEN)
            .dueDate(LocalDate.of(2026, 3, 17))
            .build();
    when(scores.findById(1L)).thenReturn(score);
    op = ExternalOperation.start(ExternalOperationType.BILLET_ISSUE, 1L, "SN-1");
    ReflectionTestUtils.setField(op, "id", OP_ID);
  }

  private static BilletResponse boleto(String vencimento) {
    return new BilletResponse(
        "ACME", "2026-03-02", vencimento, "SN-1", "NN-1", "EM_ABERTO", BigDecimal.TEN, 1L);
  }

  @Test
  @DisplayName("Sicoob conhece o seuNumero => registra o boleto localmente (T2) sem reemitir")
  void boletoExisteNoSicoob() throws Exception {
    when(query.findBySeuNumero(10L, "SN-1")).thenReturn(boleto("2026-03-17T00:00:00-03:00"));

    reconciler.reconcile(op);

    verify(billetService).registerIssuedBillet(1L, "NN-1", "SN-1", null, OP_ID);
  }

  @Test
  @DisplayName("Vencimento emitido diferente do local (escolhido pelo operador) é recuperado")
  void recuperaVencimentoEscolhido() throws Exception {
    when(query.findBySeuNumero(10L, "SN-1")).thenReturn(boleto("2026-04-10"));

    reconciler.reconcile(op);

    verify(billetService)
        .registerIssuedBillet(1L, "NN-1", "SN-1", LocalDate.of(2026, 4, 10), OP_ID);
  }

  @Test
  @DisplayName("Consulta OK e seuNumero ausente => boleto não foi criado => FAILED")
  void boletoNaoExiste() throws Exception {
    when(query.findBySeuNumero(10L, "SN-1")).thenReturn(null);

    reconciler.reconcile(op);

    verify(operations).markFailed(eq(OP_ID), anyString());
    verify(billetService, never())
        .registerIssuedBillet(anyLong(), anyString(), anyString(), any(), anyLong());
  }

  @Test
  @DisplayName("Consulta ao Sicoob falha => só registra tentativa; NUNCA conclui FAILED")
  void consultaFalha() throws Exception {
    when(query.findBySeuNumero(10L, "SN-1")).thenThrow(new BilletException("Sicoob fora"));

    reconciler.reconcile(op);

    verify(operations).recordReconciliationAttempt(eq(OP_ID), anyString());
    verify(operations, never()).markFailed(anyLong(), anyString());
  }

  @Test
  @DisplayName("Agrupamento removido => operação FAILED")
  void agrupamentoRemovido() {
    when(scores.findById(1L)).thenThrow(new CombinedScoreException("não encontrado"));

    reconciler.reconcile(op);

    verify(operations).markFailed(eq(OP_ID), anyString());
  }
}
