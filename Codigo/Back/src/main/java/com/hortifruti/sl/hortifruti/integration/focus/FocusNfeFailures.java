package com.hortifruti.sl.hortifruti.integration.focus;

import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.ResourceAccessException;

/**
 * Classificação das falhas da Focus NFe, para que a camada de aplicação decida entre "não existe",
 * "rejeição definitiva" e "desfecho incerto" sem conhecer as exceções do cliente HTTP.
 */
public final class FocusNfeFailures {

  private FocusNfeFailures() {}

  /** A Focus respondeu 404 (em qualquer ponto da cadeia de causas): a ref não existe lá. */
  public static boolean isNotFound(Throwable error) {
    for (Throwable cause = error; cause != null; cause = cause.getCause()) {
      if (cause instanceof HttpClientErrorException.NotFound) {
        return true;
      }
      if (cause.getCause() == cause) {
        break;
      }
    }
    return false;
  }

  /** A própria Focus recusou a requisição com um 4xx (rejeição explícita, não transitória). */
  public static boolean isClientRejection(Throwable error) {
    return error instanceof HttpClientErrorException;
  }

  /** Falha de rede (timeout, conexão resetada): a Focus pode ou não ter processado a requisição. */
  public static boolean isNetworkFailure(Throwable error) {
    return error instanceof ResourceAccessException;
  }
}
