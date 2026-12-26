package com.hortifruti.sl.hortifruti.service.invoice;

/**
 * Arquivo fiscal (DANFE em PDF ou XML) pronto para entrega. {@code contentType} é o tipo MIME
 * ({@code application/pdf} ou {@code application/xml}); montar a resposta HTTP é do controller.
 */
public record FiscalFileDownload(byte[] content, String contentType, String fileName) {

  public static final String PDF = "application/pdf";
  public static final String XML = "application/xml";
}
