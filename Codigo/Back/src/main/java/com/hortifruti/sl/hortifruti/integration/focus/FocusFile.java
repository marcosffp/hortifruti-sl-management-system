package com.hortifruti.sl.hortifruti.integration.focus;

import org.springframework.http.MediaType;

/**
 * Tipo de arquivo baixado da Focus NFe, enviado no {@code Accept}. {@link #ANY} não restringe o
 * formato (a Focus responde com o que o caminho indicar).
 */
public enum FocusFile {
  XML(MediaType.APPLICATION_XML),
  PDF(MediaType.APPLICATION_PDF),
  ANY(MediaType.ALL);

  private final MediaType mediaType;

  FocusFile(MediaType mediaType) {
    this.mediaType = mediaType;
  }

  MediaType mediaType() {
    return mediaType;
  }
}
