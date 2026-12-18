package com.hortifruti.sl.hortifruti.dto.operation;

import com.hortifruti.sl.hortifruti.model.operation.ExternalOperation;
import com.hortifruti.sl.hortifruti.model.operation.ExternalOperationStatus;
import com.hortifruti.sl.hortifruti.model.operation.ExternalOperationType;
import java.time.LocalDateTime;

public record ExternalOperationResponse(
    Long id,
    ExternalOperationType type,
    ExternalOperationStatus status,
    Long combinedScoreId,
    String externalRef,
    int attempts,
    String lastError,
    LocalDateTime createdAt,
    LocalDateTime updatedAt,
    LocalDateTime finishedAt,
    String resolvedBy,
    boolean open) {

  public static ExternalOperationResponse from(ExternalOperation op) {
    return new ExternalOperationResponse(
        op.getId(),
        op.getOperationType(),
        op.getStatus(),
        op.getCombinedScoreId(),
        op.getExternalRef(),
        op.getAttempts(),
        op.getLastError(),
        op.getCreatedAt(),
        op.getUpdatedAt(),
        op.getFinishedAt(),
        op.getResolvedBy(),
        op.getStatus().isOpen());
  }
}
