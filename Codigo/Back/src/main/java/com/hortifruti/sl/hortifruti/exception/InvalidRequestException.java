package com.hortifruti.sl.hortifruti.exception;

import org.springframework.http.HttpStatus;

/**
 * Entrada <b>comprovadamente inválida do cliente</b> detectada fora do Bean Validation (parâmetro
 * que só se valida ao ser interpretado, página/tamanho inválidos etc.). Responde {@code 400} com o
 * mesmo corpo de {@code MethodArgumentNotValidException} ({@code error = "Erro de validação"}).
 *
 * <p>Existe para que {@link IllegalArgumentException} deixe de ser tratada como erro de cliente:
 * ela é lançada também por bugs e por estado interno inválido, e mapeá-la para 400 mascarava esses
 * defeitos e devolvia texto técnico. Só use esta exceção quando a causa for, de fato, o que o
 * cliente enviou, e escreva uma mensagem própria para exibição.
 */
public class InvalidRequestException extends DomainException {

  public InvalidRequestException(String message) {
    super(message);
  }

  public InvalidRequestException(String message, Throwable cause) {
    super(message, cause);
  }

  @Override
  public HttpStatus getHttpStatus() {
    return HttpStatus.BAD_REQUEST;
  }

  @Override
  public String getErrorTitle() {
    return "Erro de validação";
  }
}
