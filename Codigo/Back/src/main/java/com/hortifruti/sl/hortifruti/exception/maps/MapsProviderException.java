package com.hortifruti.sl.hortifruti.exception.maps;

import com.hortifruti.sl.hortifruti.exception.DomainException;
import org.springframework.http.HttpStatus;

/**
 * Falha do fornecedor de mapas (Google Places ou OSRM): indisponível, estourou o prazo, respondeu
 * fora do formato ou recusou a chave. A mensagem é genérica de propósito: detalhes do fornecedor
 * (que podem citar chave, IP ou cota) ficam só no log, nunca no corpo da resposta.
 */
public class MapsProviderException extends DomainException {

  public MapsProviderException(String message, Throwable cause) {
    super(message, cause);
  }

  public MapsProviderException(String message) {
    super(message);
  }

  @Override
  public HttpStatus getHttpStatus() {
    return HttpStatus.BAD_GATEWAY;
  }

  @Override
  public String getErrorTitle() {
    return "Serviço de mapas indisponível";
  }

  @Override
  public boolean isSevere() {
    return true;
  }
}
