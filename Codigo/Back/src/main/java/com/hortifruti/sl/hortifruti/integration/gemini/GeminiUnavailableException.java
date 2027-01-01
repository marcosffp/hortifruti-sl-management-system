package com.hortifruti.sl.hortifruti.integration.gemini;

/** HTTP 503 do Gemini: sobrecarga normalmente passageira, elegível a nova tentativa. */
public class GeminiUnavailableException extends GeminiCallException {

  public GeminiUnavailableException(Throwable cause) {
    super(cause);
  }
}
