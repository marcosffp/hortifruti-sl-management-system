package com.hortifruti.sl.hortifruti.service.operation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.hortifruti.sl.hortifruti.dto.operation.ExternalOperationResponse;
import com.hortifruti.sl.hortifruti.exception.operation.ExternalOperationAdminException;
import com.hortifruti.sl.hortifruti.model.operation.ExternalOperation;
import com.hortifruti.sl.hortifruti.model.operation.ExternalOperationStatus;
import com.hortifruti.sl.hortifruti.model.operation.ExternalOperationType;
import com.hortifruti.sl.hortifruti.repository.operation.ExternalOperationRepository;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;

class ExternalOperationAdminServiceTest {

  ExternalOperationRepository repository = mock(ExternalOperationRepository.class);
  ExternalOperationService operations = mock(ExternalOperationService.class);
  ExternalOperationReconciler reconciler = mock(ExternalOperationReconciler.class);
  ExternalOperationAdminService service;

  @BeforeEach
  void setUp() {
    when(reconciler.type()).thenReturn(ExternalOperationType.NFE_ISSUE);
    service = new ExternalOperationAdminService(repository, operations, List.of(reconciler));
  }

  private ExternalOperation op(long id, ExternalOperationType type) {
    ExternalOperation op = ExternalOperation.start(type, 1L, "ref-" + id);
    ReflectionTestUtils.setField(op, "id", id);
    when(repository.findById(id)).thenReturn(Optional.of(op));
    return op;
  }

  @Test
  @DisplayName("Operação inexistente => 404")
  void inexistente() {
    when(repository.findById(9L)).thenReturn(Optional.empty());
    assertThatThrownBy(() -> service.get(9L))
        .isInstanceOfSatisfying(
            ExternalOperationAdminException.class,
            e -> assertThat(e.getHttpStatus()).isEqualTo(HttpStatus.NOT_FOUND));
  }

  @Test
  @DisplayName("Resumo traz a contagem de TODAS as situações")
  void resumo() {
    when(repository.countByStatus(ExternalOperationStatus.UNKNOWN)).thenReturn(3L);
    var resumo = service.summary();
    assertThat(resumo).containsKeys(ExternalOperationStatus.values());
    assertThat(resumo.get(ExternalOperationStatus.UNKNOWN)).isEqualTo(3L);
  }

  @Test
  @DisplayName("Conciliar agora: usa o reconciliador do tipo e devolve o estado atualizado")
  void reconciliarAgora() {
    op(1, ExternalOperationType.NFE_ISSUE);
    ExternalOperationResponse r = service.reconcileNow(1L, "gerente");
    verify(reconciler).reconcile(org.mockito.ArgumentMatchers.any());
    assertThat(r.id()).isEqualTo(1L);
  }

  @Test
  @DisplayName("Conciliar agora: falha do reconciliador vira tentativa registrada, não erro")
  void reconciliarFalha() {
    ExternalOperation o = op(1, ExternalOperationType.NFE_ISSUE);
    doThrow(new IllegalStateException("Focus fora")).when(reconciler).reconcile(o);
    service.reconcileNow(1L, "gerente");
    verify(operations).recordReconciliationAttempt(eq(1L), anyString());
  }

  @Test
  @DisplayName("Conciliar operação já encerrada => 409")
  void reconciliarEncerrada() {
    ExternalOperation o = op(1, ExternalOperationType.NFE_ISSUE);
    o.markSucceeded();
    assertThatThrownBy(() -> service.reconcileNow(1L, "g"))
        .isInstanceOfSatisfying(
            ExternalOperationAdminException.class,
            e -> assertThat(e.getHttpStatus()).isEqualTo(HttpStatus.CONFLICT));
  }

  @Test
  @DisplayName("Conciliar tipo sem reconciliador => 422")
  void tipoSemReconciliador() {
    op(2, ExternalOperationType.BILLET_CANCEL);
    assertThatThrownBy(() -> service.reconcileNow(2L, "g"))
        .isInstanceOfSatisfying(
            ExternalOperationAdminException.class,
            e -> assertThat(e.getHttpStatus()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY));
  }

  @Test
  @DisplayName("Encerrar manualmente (UNKNOWN): FAILED, auditado com usuário e justificativa")
  void encerrarManual() {
    ExternalOperation o = op(3, ExternalOperationType.NFE_ISSUE);
    o.markUnknown("timeout");

    ExternalOperationResponse r =
        service.resolveAsNotExecuted(3L, "gerente@x", "Confirmei na Focus que a ref não existe");

    assertThat(r.status()).isEqualTo(ExternalOperationStatus.FAILED);
    assertThat(r.resolvedBy()).isEqualTo("gerente@x");
    assertThat(r.lastError()).contains("gerente@x").contains("Confirmei na Focus");
    verify(repository).save(o);
  }

  @Test
  @DisplayName("Encerrar manualmente exige justificativa de 10+ caracteres")
  void justificativaObrigatoria() {
    op(3, ExternalOperationType.NFE_ISSUE);
    assertThatThrownBy(() -> service.resolveAsNotExecuted(3L, "g", " curta "))
        .isInstanceOfSatisfying(
            ExternalOperationAdminException.class,
            e -> assertThat(e.getHttpStatus()).isEqualTo(HttpStatus.BAD_REQUEST));
    assertThatThrownBy(() -> service.resolveAsNotExecuted(3L, "g", null))
        .isInstanceOf(ExternalOperationAdminException.class);
    verify(repository, never()).save(org.mockito.ArgumentMatchers.any());
  }

  @Test
  @DisplayName(
      "NUNCA encerra manualmente EXTERNAL_CONFIRMED (o externo já executou) nem operação encerrada")
  void naoEncerraConfirmadaNemEncerrada() {
    ExternalOperation confirmada = op(4, ExternalOperationType.NFE_ISSUE);
    confirmada.markExternalConfirmed("db caiu");
    ExternalOperation encerrada = op(5, ExternalOperationType.NFE_ISSUE);
    encerrada.markSucceeded();

    for (long id : new long[] {4, 5}) {
      assertThatThrownBy(
              () -> service.resolveAsNotExecuted(id, "g", "justificativa longa o bastante"))
          .isInstanceOfSatisfying(
              ExternalOperationAdminException.class,
              e -> assertThat(e.getHttpStatus()).isEqualTo(HttpStatus.CONFLICT));
    }
    verify(repository, never()).save(org.mockito.ArgumentMatchers.any());
    assertThat(confirmada.getStatus()).isEqualTo(ExternalOperationStatus.EXTERNAL_CONFIRMED);
  }

  @Test
  @DisplayName("Entidade também recusa a transição manual inválida (defesa em profundidade)")
  void entidadeRecusa() {
    ExternalOperation o = ExternalOperation.start(ExternalOperationType.NFE_ISSUE, 1L, "r");
    o.markExternalConfirmed("x");
    assertThatThrownBy(() -> o.resolveManuallyAsNotExecuted("g", "nota"))
        .isInstanceOf(IllegalStateException.class);
  }

  private static long unused() {
    return anyLong();
  }
}
