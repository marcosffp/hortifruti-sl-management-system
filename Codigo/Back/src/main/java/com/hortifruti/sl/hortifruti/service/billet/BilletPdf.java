package com.hortifruti.sl.hortifruti.service.billet;

/**
 * PDF de boleto como resultado de aplicação (sem tipos HTTP). {@code fileName} é o nome sugerido
 * para download ({@code null} = sem nome, caso do PDF vazio devolvido quando a integração com o
 * Sicoob está desativada). Quem fala HTTP (controller) decide o status, o {@code Content-Type} e o
 * {@code Content-Disposition}.
 */
public record BilletPdf(byte[] content, String fileName) {

  public static BilletPdf empty() {
    return new BilletPdf(new byte[0], null);
  }
}
