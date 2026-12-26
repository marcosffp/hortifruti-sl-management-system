package com.hortifruti.sl.hortifruti.exception.cielo;

/** Já existe um envio em andamento (409). */
public class CieloEnvioEmAndamentoException extends RuntimeException {

  public CieloEnvioEmAndamentoException() {
    super("Outro envio está em andamento. Tente novamente em instantes.");
  }
}
