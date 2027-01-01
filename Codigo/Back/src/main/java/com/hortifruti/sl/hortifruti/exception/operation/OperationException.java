package com.hortifruti.sl.hortifruti.exception.operation;

import com.hortifruti.sl.hortifruti.exception.DomainException;
import org.springframework.http.HttpStatus;

/**
 * Erro da camada de operações idempotentes. Carrega um {@code code} de máquina (o frontend decide o
 * que fazer por ele, não pelo texto) e, quando existe, o estado da operação original.
 */
public class OperationException extends DomainException {

  private final HttpStatus status;
  private final String code;
  private final String operationState;

  private OperationException(HttpStatus status, String code, String message, String state) {
    super(message);
    this.status = status;
    this.code = code;
    this.operationState = state;
  }

  /** Operação inexistente OU de outro usuário: indistinguíveis de propósito (sem enumeração). */
  public static OperationException notFound() {
    return new OperationException(
        HttpStatus.NOT_FOUND, "OPERATION_NOT_FOUND", "Operação não encontrada.", null);
  }

  public static OperationException invalidKey() {
    return new OperationException(
        HttpStatus.BAD_REQUEST,
        "INVALID_IDEMPOTENCY_KEY",
        "Chave de idempotência inválida: use de 16 a 64 caracteres (letras, números, '-' ou '_').",
        null);
  }

  /** A chave já pertence a outra operação (outro usuário ou outro tipo). */
  public static OperationException keyConflict() {
    return new OperationException(
        HttpStatus.CONFLICT,
        "IDEMPOTENCY_KEY_CONFLICT",
        "Esta chave de operação já foi usada por outra operação.",
        null);
  }

  /** A mesma chave chegou com conteúdo diferente: NÃO é a operação original. */
  public static OperationException payloadMismatch() {
    return new OperationException(
        HttpStatus.UNPROCESSABLE_ENTITY,
        "IDEMPOTENCY_KEY_REUSED",
        "Esta chave de operação já foi usada com um conteúdo diferente. "
            + "Inicie uma nova operação.",
        null);
  }

  public static OperationException inProgress(String state) {
    return new OperationException(
        HttpStatus.CONFLICT,
        "OPERATION_IN_PROGRESS",
        "A operação original ainda está em processamento. Consulte o status.",
        state);
  }

  public static OperationException resultUnknown(String detail) {
    return new OperationException(
        HttpStatus.CONFLICT,
        "OPERATION_RESULT_UNKNOWN",
        "Não foi possível confirmar o resultado da operação original"
            + (detail == null || detail.isBlank() ? "." : ": " + detail)
            + " Verifique antes de repetir.",
        "UNKNOWN");
  }

  public static OperationException previousFailure(String detail) {
    return new OperationException(
        HttpStatus.UNPROCESSABLE_ENTITY,
        "OPERATION_FAILED",
        detail == null || detail.isBlank() ? "A operação original falhou." : detail,
        "FAILED");
  }

  public static OperationException cancelled() {
    return new OperationException(
        HttpStatus.CONFLICT,
        "OPERATION_CANCELLED",
        "A operação foi cancelada antes de ser processada.",
        "CANCELLED");
  }

  public static OperationException notCancellable(String state) {
    return new OperationException(
        HttpStatus.CONFLICT,
        "OPERATION_NOT_CANCELLABLE",
        "A operação já foi concluída (" + state + "); não há o que cancelar.",
        state);
  }

  @Override
  public HttpStatus getHttpStatus() {
    return status;
  }

  @Override
  public String getErrorTitle() {
    return "Operação";
  }

  public String getCode() {
    return code;
  }

  public String getOperationState() {
    return operationState;
  }
}
