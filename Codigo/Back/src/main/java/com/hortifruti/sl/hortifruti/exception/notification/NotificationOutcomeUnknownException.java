package com.hortifruti.sl.hortifruti.exception.notification;

/**
 * O envio foi INICIADO no provedor (e-mail/WhatsApp), mas não há como saber se a mensagem foi
 * entregue: falha de I/O, queda de conexão, timeout ou erro depois de parte dos envios. É diferente
 * de {@link NotificationException}, que significa recusa/validação ANTES de qualquer envio.
 *
 * <p>Estende {@code NotificationException} para manter a compatibilidade com quem já captura o tipo
 * base (mesmo status HTTP e título), mas quem precisa distinguir (a camada de operações
 * idempotentes) captura ESTE tipo primeiro. O resultado é registrado como {@code UNKNOWN} e a
 * operação NUNCA é reenviada automaticamente: o provedor não oferece idempotência, então repetir o
 * envio poderia duplicar a mensagem.
 */
public class NotificationOutcomeUnknownException extends NotificationException {

  public NotificationOutcomeUnknownException(String message) {
    super(message);
  }

  public NotificationOutcomeUnknownException(String message, Throwable cause) {
    super(message, cause);
  }
}
