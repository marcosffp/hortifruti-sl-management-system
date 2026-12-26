package com.hortifruti.sl.hortifruti.model.operation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class ExternalOperationTest {

  private ExternalOperation nova() {
    return ExternalOperation.start(ExternalOperationType.NFE_ISSUE, 1L, "ref-1");
  }

  @Test
  @DisplayName("Nasce STARTED, aberta, sem finishedAt")
  void nasceAberta() {
    ExternalOperation op = nova();
    assertThat(op.getStatus()).isEqualTo(ExternalOperationStatus.STARTED);
    assertThat(op.getStatus().isOpen()).isTrue();
    assertThat(op.getFinishedAt()).isNull();
    assertThat(op.getCreatedAt()).isNotNull();
  }

  @Test
  @DisplayName(
      "Estados abertos: STARTED, EXTERNAL_CONFIRMED e UNKNOWN; fechados: SUCCEEDED e FAILED")
  void abertosEFechados() {
    assertThat(ExternalOperationStatus.open())
        .containsExactlyInAnyOrder(
            ExternalOperationStatus.STARTED,
            ExternalOperationStatus.EXTERNAL_CONFIRMED,
            ExternalOperationStatus.UNKNOWN);
    assertThat(ExternalOperationStatus.SUCCEEDED.isOpen()).isFalse();
    assertThat(ExternalOperationStatus.FAILED.isOpen()).isFalse();
  }

  @Test
  @DisplayName("UNKNOWN ainda é aberta e pode ser resolvida depois (reconciliação)")
  void unknownResolveDepois() {
    ExternalOperation op = nova();
    op.markUnknown("timeout");
    assertThat(op.getFinishedAt()).isNull();
    op.markSucceeded();
    assertThat(op.getStatus()).isEqualTo(ExternalOperationStatus.SUCCEEDED);
    assertThat(op.getFinishedAt()).isNotNull();
    assertThat(op.getLastError()).isNull();
  }

  @Test
  @DisplayName("EXTERNAL_CONFIRMED guarda o motivo e fecha em SUCCEEDED")
  void externalConfirmed() {
    ExternalOperation op = nova();
    op.markExternalConfirmed("db caiu");
    assertThat(op.getLastError()).isEqualTo("db caiu");
    assertThat(op.getStatus().isOpen()).isTrue();
    op.markSucceeded();
    assertThat(op.getStatus()).isEqualTo(ExternalOperationStatus.SUCCEEDED);
  }

  @Test
  @DisplayName("Operação encerrada não aceita nova transição (evita sobrescrever desfecho)")
  void encerradaNaoMuda() {
    ExternalOperation op = nova();
    op.markFailed("recusada");
    assertThatThrownBy(op::markSucceeded).isInstanceOf(IllegalStateException.class);
    assertThatThrownBy(() -> op.markUnknown("x")).isInstanceOf(IllegalStateException.class);
    assertThat(op.getStatus()).isEqualTo(ExternalOperationStatus.FAILED);
  }

  @Test
  @DisplayName("Mensagem de erro é truncada em 500 caracteres (coluna VARCHAR(500))")
  void truncaErro() {
    ExternalOperation op = nova();
    op.markUnknown("x".repeat(2000));
    assertThat(op.getLastError()).hasSize(500);
  }

  @Test
  @DisplayName("Tentativa de conciliação conta e guarda a nota sem mudar o estado")
  void tentativaDeConciliacao() {
    ExternalOperation op = nova();
    op.recordReconciliationAttempt("Focus fora do ar");
    op.recordReconciliationAttempt("Focus fora do ar");
    assertThat(op.getAttempts()).isEqualTo(2);
    assertThat(op.getStatus()).isEqualTo(ExternalOperationStatus.STARTED);
    assertThat(op.getLastError()).isEqualTo("Focus fora do ar");
  }
}
