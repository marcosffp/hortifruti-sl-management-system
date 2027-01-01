package com.hortifruti.sl.hortifruti.dto.notification;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * Resposta de um envio. {@code operationId}/{@code operationState} só vêm quando o cliente enviou
 * {@code Idempotency-Key}: {@code operationState} é o estado PERSISTIDO do envio ({@code
 * SUCCEEDED}, {@code FAILED}, {@code UNKNOWN} — resultado NÃO confirmado — ou {@code PROCESSING}).
 * {@code success=false} com {@code operationState=UNKNOWN} NÃO significa que a mensagem não foi
 * enviada.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record NotificationResponse(
    boolean success,
    String message,
    String emailStatus,
    String whatsappStatus,
    String operationId,
    String operationState) {

  public NotificationResponse(
      boolean success, String message, String emailStatus, String whatsappStatus) {
    this(success, message, emailStatus, whatsappStatus, null, null);
  }

  public NotificationResponse(boolean success, String message) {
    this(success, message, "N/A", "N/A", null, null);
  }

  public static NotificationResponse withStatuses(
      boolean success, String message, String emailStatus, String whatsappStatus) {
    return new NotificationResponse(success, message, emailStatus, whatsappStatus);
  }

  public NotificationResponse withOperation(String operationId, String operationState) {
    return new NotificationResponse(
        success, message, emailStatus, whatsappStatus, operationId, operationState);
  }
}
