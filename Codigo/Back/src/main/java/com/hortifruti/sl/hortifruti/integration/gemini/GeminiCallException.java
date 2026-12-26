package com.hortifruti.sl.hortifruti.integration.gemini;

/** Falha de transporte ou HTTP na chamada ao Gemini; a causa original é preservada. */
public class GeminiCallException extends RuntimeException {

  public GeminiCallException(Throwable cause) {
    super(cause.getMessage(), cause);
  }
}
