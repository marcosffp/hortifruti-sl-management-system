package com.hortifruti.sl.hortifruti.service.billet;

import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.hortifruti.sl.hortifruti.dto.billet.BilletResponse;
import com.hortifruti.sl.hortifruti.exception.billet.BilletException;
import com.hortifruti.sl.hortifruti.model.operation.ExternalOperation;
import com.hortifruti.sl.hortifruti.model.operation.ExternalOperationType;
import com.hortifruti.sl.hortifruti.service.operation.ExternalOperationService;
import java.math.BigDecimal;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

/** Conciliação de baixa de boleto: decide pela situação REAL no Sicoob; nunca repete a baixa. */
class BilletCancelReconcilerTest {

  private static final long OP_ID = 12L;

  BilletQuery query = mock(BilletQuery.class);
  BilletCancel billetCancel = mock(BilletCancel.class);
  ExternalOperationService operations = mock(ExternalOperationService.class);
  BilletCancelReconciler reconciler;
  ExternalOperation op;

  @BeforeEach
  void setUp() {
    reconciler = new BilletCancelReconciler(query, billetCancel, operations);
    op = ExternalOperation.start(ExternalOperationType.BILLET_CANCEL, 7L, "NN-7");
    ReflectionTestUtils.setField(op, "id", OP_ID);
  }

  private void situacao(String s) throws Exception {
    when(query.getBilletByOurNumber("NN-7"))
        .thenReturn(new BilletResponse("ACME", "d", "v", "SN", "NN-7", s, BigDecimal.TEN, 7L));
  }

  @Test
  @DisplayName("Baixado no Sicoob => aplica o efeito local e fecha SUCCEEDED")
  void baixado() throws Exception {
    situacao("Baixado");
    when(billetCancel.applyLocalCancellation(7L, "NN-7")).thenReturn(true);

    reconciler.reconcile(op);

    verify(operations).markSucceeded(OP_ID);
  }

  @Test
  @DisplayName("Baixado, mas o local ainda falha => só registra tentativa")
  void baixadoLocalFalha() throws Exception {
    situacao("Baixado");
    when(billetCancel.applyLocalCancellation(7L, "NN-7")).thenReturn(false);

    reconciler.reconcile(op);

    verify(operations, never()).markSucceeded(anyLong());
    verify(operations).recordReconciliationAttempt(eq(OP_ID), anyString());
  }

  @Test
  @DisplayName("Liquidado => a baixa NÃO ocorreu (FAILED); nada é cancelado localmente")
  void liquidado() throws Exception {
    situacao("Liquidado");

    reconciler.reconcile(op);

    verify(operations).markFailed(eq(OP_ID), anyString());
    verify(billetCancel, never()).applyLocalCancellation(any(), anyString());
  }

  @Test
  @DisplayName("Em aberto => baixa não efetivada (FAILED)")
  void emAberto() throws Exception {
    situacao("Em Aberto");

    reconciler.reconcile(op);

    verify(operations).markFailed(eq(OP_ID), anyString());
  }

  @Test
  @DisplayName("Consulta falha => só registra tentativa; NUNCA conclui por suposição")
  void consultaFalha() throws Exception {
    when(query.getBilletByOurNumber("NN-7")).thenThrow(new BilletException("fora"));

    reconciler.reconcile(op);

    verify(operations).recordReconciliationAttempt(eq(OP_ID), anyString());
    verify(operations, never()).markFailed(anyLong(), anyString());
    verify(operations, never()).markSucceeded(anyLong());
  }

  private static <T> T any() {
    return org.mockito.ArgumentMatchers.any();
  }
}
