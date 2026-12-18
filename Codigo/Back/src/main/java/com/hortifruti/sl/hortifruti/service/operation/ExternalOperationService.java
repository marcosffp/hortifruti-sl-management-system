package com.hortifruti.sl.hortifruti.service.operation;

import com.hortifruti.sl.hortifruti.model.operation.ExternalOperation;
import com.hortifruti.sl.hortifruti.model.operation.ExternalOperationStatus;
import com.hortifruti.sl.hortifruti.model.operation.ExternalOperationType;
import com.hortifruti.sl.hortifruti.repository.operation.ExternalOperationRepository;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Ponto único de escrita de {@link ExternalOperation}. Cada método é uma transação curta e NUNCA
 * fala com sistema externo. Os métodos {@code begin*} entram na transação do chamador (T1), para
 * que o registro da operação e a verificação de duplicidade sejam atômicos com o lock do
 * agrupamento; os {@code mark*} funcionam tanto dentro de T2 quanto sozinhos.
 */
@Service
@RequiredArgsConstructor
public class ExternalOperationService {

  private static final ZoneId BRAZIL_ZONE = ZoneId.of("America/Sao_Paulo");

  private final ExternalOperationRepository repository;

  /**
   * Operação aberta (STARTED/UNKNOWN/EXTERNAL_CONFIRMED) do mesmo tipo e agrupamento, se houver.
   */
  @Transactional(readOnly = true)
  public Optional<ExternalOperation> findOpen(Long combinedScoreId, ExternalOperationType type) {
    return repository.findFirstByCombinedScoreIdAndOperationTypeAndStatusIn(
        combinedScoreId, type, ExternalOperationStatus.open());
  }

  /** Registra a operação. Deve ser chamado com o agrupamento já travado (FOR UPDATE). */
  @Transactional
  public ExternalOperation begin(
      ExternalOperationType type, Long combinedScoreId, String externalRef) {
    return repository.save(ExternalOperation.start(type, combinedScoreId, externalRef));
  }

  @Transactional
  public void markSucceeded(Long operationId) {
    ExternalOperation op = load(operationId);
    if (op.getStatus() == ExternalOperationStatus.SUCCEEDED) {
      return; // idempotente: requisição original e conciliação podem concluir a mesma operação
    }
    op.markSucceeded();
    repository.save(op);
  }

  @Transactional
  public void markFailed(Long operationId, String reason) {
    ExternalOperation op = load(operationId);
    op.markFailed(reason);
    repository.save(op);
  }

  @Transactional
  public void markUnknown(Long operationId, String reason) {
    ExternalOperation op = load(operationId);
    op.markUnknown(reason);
    repository.save(op);
  }

  @Transactional
  public void markExternalConfirmed(Long operationId, String reason) {
    ExternalOperation op = load(operationId);
    op.markExternalConfirmed(reason);
    repository.save(op);
  }

  @Transactional
  public void recordReconciliationAttempt(Long operationId, String note) {
    ExternalOperation op = load(operationId);
    op.recordReconciliationAttempt(note);
    repository.save(op);
  }

  @Transactional(readOnly = true)
  public Optional<ExternalOperation> findById(Long operationId) {
    return repository.findById(operationId);
  }

  public LocalDateTime now() {
    return LocalDateTime.now(BRAZIL_ZONE);
  }

  private ExternalOperation load(Long operationId) {
    return repository
        .findById(operationId)
        .orElseThrow(
            () ->
                new IllegalStateException(
                    "Operação externa " + operationId + " não encontrada para atualização."));
  }
}
