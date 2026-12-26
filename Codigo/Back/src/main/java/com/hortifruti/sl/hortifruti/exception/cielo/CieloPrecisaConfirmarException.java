package com.hortifruti.sl.hortifruti.exception.cielo;

/** O envio apagaria um período maior que o novo: o usuário precisa confirmar (409). */
public class CieloPrecisaConfirmarException extends RuntimeException {

  public CieloPrecisaConfirmarException(String mensagem) {
    super(mensagem);
  }
}
