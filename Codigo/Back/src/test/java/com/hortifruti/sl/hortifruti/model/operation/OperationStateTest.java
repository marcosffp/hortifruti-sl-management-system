package com.hortifruti.sl.hortifruti.model.operation;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;

/** Estado agregado derivado dos itens: nunca gravado, então nunca diverge dos itens. */
class OperationStateTest {

  private static OperationState of(OperationItemStatus... statuses) {
    return OperationState.derive(OperationCounts.of(List.of(statuses)));
  }

  private static final OperationItemStatus P = OperationItemStatus.PENDING;
  private static final OperationItemStatus R = OperationItemStatus.PROCESSING;
  private static final OperationItemStatus S = OperationItemStatus.SUCCEEDED;
  private static final OperationItemStatus F = OperationItemStatus.FAILED;
  private static final OperationItemStatus U = OperationItemStatus.UNKNOWN;
  private static final OperationItemStatus C = OperationItemStatus.CANCELLED;

  @Test
  void semItensEPendente() {
    assertThat(of()).isEqualTo(OperationState.PENDING);
  }

  @Test
  void todosPendentes() {
    assertThat(of(P, P)).isEqualTo(OperationState.PENDING);
  }

  @Test
  void algumEmProcessamentoEProcessing() {
    assertThat(of(R, P, S)).isEqualTo(OperationState.PROCESSING);
  }

  @Test
  void pendentesComConcluidosAindaEProcessing() {
    // o lote já começou: não é mais "pendente", e ainda não terminou
    assertThat(of(S, P)).isEqualTo(OperationState.PROCESSING);
  }

  @Test
  void todosEnviadosESucesso() {
    assertThat(of(S, S, S)).isEqualTo(OperationState.SUCCEEDED);
  }

  @Test
  void todosFalhosEFalha() {
    assertThat(of(F, F)).isEqualTo(OperationState.FAILED);
  }

  @Test
  void todosIncertosEDesconhecido() {
    assertThat(of(U, U)).isEqualTo(OperationState.UNKNOWN);
  }

  @Test
  void todosCanceladosECancelado() {
    assertThat(of(C, C)).isEqualTo(OperationState.CANCELLED);
  }

  @Test
  void resultadosDiferentesSaoParcial() {
    assertThat(of(S, F)).isEqualTo(OperationState.PARTIAL);
    assertThat(of(S, U)).isEqualTo(OperationState.PARTIAL);
    assertThat(of(F, U)).isEqualTo(OperationState.PARTIAL);
    assertThat(of(S, C)).isEqualTo(OperationState.PARTIAL);
  }

  @Test
  void incertoNuncaViraFalhaNemSucessoNoAgregado() {
    assertThat(of(U)).isEqualTo(OperationState.UNKNOWN);
    assertThat(of(U)).isNotIn(OperationState.FAILED, OperationState.SUCCEEDED);
  }

  @Test
  void concluidoNaoPodeSerCancelado() {
    assertThat(OperationState.SUCCEEDED.isSettled()).isTrue();
    assertThat(OperationState.UNKNOWN.isSettled()).isTrue();
    assertThat(OperationState.PARTIAL.isSettled()).isTrue();
    assertThat(OperationState.PENDING.isSettled()).isFalse();
    assertThat(OperationState.PROCESSING.isSettled()).isFalse();
  }
}
