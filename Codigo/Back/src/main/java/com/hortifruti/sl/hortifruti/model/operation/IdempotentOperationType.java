package com.hortifruti.sl.hortifruti.model.operation;

/** Tipo de uma {@link IdempotentOperation}: define o que cada item representa. */
public enum IdempotentOperationType {
  /** Envio de documentos a clientes; um item por cliente ({@code client:<id>}). */
  NOTIFICATION_CLIENT,
  /** Envio à contabilidade; um único item ({@code accounting}). */
  NOTIFICATION_ACCOUNTING,
  /** Importação de extrato bancário via API; um item por banco/período. */
  STATEMENT_IMPORT
}
