package com.hortifruti.sl.hortifruti.exception.operation;

import com.hortifruti.sl.hortifruti.exception.DomainException;
import org.springframework.http.HttpStatus;

public class ExternalOperationAdminException extends DomainException {
  private final HttpStatus status;

  public ExternalOperationAdminException(HttpStatus status, String message) {
    super(message);
    this.status = status;
  }

  /** Fábricas semânticas: o service diz O QUE houve; o status HTTP fica na camada de exceção. */
  public static ExternalOperationAdminException notFound(String message) {
    return new ExternalOperationAdminException(HttpStatus.NOT_FOUND, message);
  }

  public static ExternalOperationAdminException conflict(String message) {
    return new ExternalOperationAdminException(HttpStatus.CONFLICT, message);
  }

  public static ExternalOperationAdminException unprocessable(String message) {
    return new ExternalOperationAdminException(HttpStatus.UNPROCESSABLE_ENTITY, message);
  }

  public static ExternalOperationAdminException invalidRequest(String message) {
    return new ExternalOperationAdminException(HttpStatus.BAD_REQUEST, message);
  }

  @Override
  public HttpStatus getHttpStatus() {
    return status;
  }

  @Override
  public String getErrorTitle() {
    return "Erro em operação externa";
  }
}
