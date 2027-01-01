package com.hortifruti.sl.hortifruti.model.operation;

import java.util.EnumSet;
import java.util.Set;

/**
 * Estado persistido de um item (destinatário/alvo) de uma operação idempotente.
 *
 * <pre>
 * PENDING ──► PROCESSING ──► SUCCEEDED   (sucesso confirmado)
 *    │            │  ╲──────► FAILED      (falha CONFIRMADA: nada foi entregue/gravado)
 *    │            │  ╲──────► UNKNOWN     (resultado não confirmado; nunca é reenviado)
 *    │            └ UNKNOWN ──► SUCCEEDED | FAILED   (só com evidência da própria execução)
 *    └──► CANCELLED                        (cancelado ANTES de ser processado)
 * </pre>
 *
 * Um item já {@code PROCESSING} não é cancelável: o envio pode já ter saído.
 */
public enum OperationItemStatus {
  PENDING,
  PROCESSING,
  SUCCEEDED,
  FAILED,
  UNKNOWN,
  CANCELLED;

  private static final Set<OperationItemStatus> CLOSED =
      EnumSet.of(SUCCEEDED, FAILED, UNKNOWN, CANCELLED);

  /** Terminal para efeito de reenvio: a operação não deve ser executada de novo. */
  public boolean isClosed() {
    return CLOSED.contains(this);
  }
}
