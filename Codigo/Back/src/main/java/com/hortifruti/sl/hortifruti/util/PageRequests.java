package com.hortifruti.sl.hortifruti.util;

import com.hortifruti.sl.hortifruti.exception.InvalidRequestException;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

/**
 * Teto único para o tamanho de página das listagens paginadas. Sem ele, {@code ?size=1000000}
 * carregava a tabela inteira em memória numa única requisição. Mesma convenção que {@code
 * ExternalOperationController} já usava (100): tamanhos maiores são reduzidos ao teto, sem erro;
 * página negativa ou tamanho {@code <= 0} continuam 400, agora via {@link InvalidRequestException}
 * (mensagem em português). Os consumidores atuais usam 10 ou 20.
 */
public final class PageRequests {

  public static final int MAX_PAGE_SIZE = 100;

  private PageRequests() {}

  public static int clampSize(int size) {
    return Math.min(size, MAX_PAGE_SIZE);
  }

  public static Pageable of(int page, int size) {
    validate(page, size);
    return PageRequest.of(page, clampSize(size));
  }

  public static Pageable of(int page, int size, Sort sort) {
    validate(page, size);
    return PageRequest.of(page, clampSize(size), sort);
  }

  /**
   * Página/tamanho inválidos são entrada do cliente: 400 com mensagem própria, não texto do Spring.
   */
  private static void validate(int page, int size) {
    if (page < 0) {
      throw new InvalidRequestException("Número da página inválido: deve ser maior ou igual a 0.");
    }
    if (size < 1) {
      throw new InvalidRequestException("Tamanho da página inválido: deve ser maior ou igual a 1.");
    }
  }
}
