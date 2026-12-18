package com.hortifruti.sl.hortifruti.exception.maps;

import com.hortifruti.sl.hortifruti.exception.DomainException;
import org.springframework.http.HttpStatus;

/** O usuário passou da cota por minuto de uma operação de mapas (autocomplete, detalhes, rota). */
public class MapsQuotaExceededException extends DomainException {

  public MapsQuotaExceededException() {
    super("Muitas consultas de mapa em pouco tempo. Aguarde alguns segundos e tente novamente.");
  }

  @Override
  public HttpStatus getHttpStatus() {
    return HttpStatus.TOO_MANY_REQUESTS;
  }

  @Override
  public String getErrorTitle() {
    return "Muitas Requisições";
  }
}
