package com.hortifruti.sl.hortifruti.dto.operation;

import com.hortifruti.sl.hortifruti.model.operation.IdempotentOperationType;
import com.hortifruti.sl.hortifruti.model.operation.OperationCounts;
import com.hortifruti.sl.hortifruti.model.operation.OperationState;
import java.time.LocalDateTime;
import java.util.List;

/**
 * Estado real de uma operação idempotente. {@code state} é derivado dos itens a cada consulta.
 * Consultar NUNCA dispara um envio.
 */
public record OperationStatusResponse(
    String operationId,
    IdempotentOperationType type,
    OperationState state,
    boolean cancelRequested,
    OperationCounts counts,
    List<OperationItemResponse> items,
    LocalDateTime createdAt,
    LocalDateTime updatedAt) {}
