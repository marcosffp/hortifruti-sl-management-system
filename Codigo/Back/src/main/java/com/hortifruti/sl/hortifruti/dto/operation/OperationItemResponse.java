package com.hortifruti.sl.hortifruti.dto.operation;

import com.fasterxml.jackson.databind.JsonNode;
import com.hortifruti.sl.hortifruti.model.operation.OperationItemStatus;
import java.time.LocalDateTime;

/** Situação de um destinatário/alvo da operação. {@code detail} é o resumo JSON do resultado. */
public record OperationItemResponse(
    String recipient,
    OperationItemStatus status,
    String message,
    JsonNode detail,
    LocalDateTime finishedAt) {}
