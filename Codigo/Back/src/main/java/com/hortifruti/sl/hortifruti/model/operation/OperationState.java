package com.hortifruti.sl.hortifruti.model.operation;

/**
 * Estado AGREGADO de uma operação, derivado dos seus itens a cada leitura (nunca gravado: não há
 * como divergir do que os itens dizem).
 */
public enum OperationState {
  /** Registrada; nenhum item foi processado ainda. */
  PENDING,
  /** Há item em processamento (ou ainda por processar com outros em curso). */
  PROCESSING,
  SUCCEEDED,
  /** Falha confirmada em todos os itens. */
  FAILED,
  /** Nenhum item confirmado; ao menos um sem confirmação. */
  UNKNOWN,
  /** Itens com desfechos diferentes (ex.: enviados + falhos, ou algum incerto). */
  PARTIAL,
  /** Todos os itens cancelados antes de serem processados. */
  CANCELLED;

  public static OperationState derive(OperationCounts c) {
    if (c.total() == 0) {
      return PENDING;
    }
    if (c.processing() > 0) {
      return PROCESSING;
    }
    if (c.pending() > 0) {
      return c.closed() > 0 ? PROCESSING : PENDING;
    }
    if (c.succeeded() == c.total()) {
      return SUCCEEDED;
    }
    if (c.failed() == c.total()) {
      return FAILED;
    }
    if (c.cancelled() == c.total()) {
      return CANCELLED;
    }
    if (c.unknown() == c.total()) {
      return UNKNOWN;
    }
    return PARTIAL;
  }

  /** Nenhum item pode mais mudar por causa de um envio: não há o que cancelar. */
  public boolean isSettled() {
    return this != PENDING && this != PROCESSING;
  }
}
