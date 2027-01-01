package com.hortifruti.sl.hortifruti.model.invoice;

/** Situação da NF-e de entrada de anulação na Sefaz. */
public enum AnnulmentStatus {
  /** Enviada à Focus NFe, aguardando a autorização da Sefaz. */
  PROCESSING,
  AUTHORIZED,
  /** Rejeitada, denegada ou cancelada — libera uma nova tentativa para a mesma nota original. */
  REJECTED,
  /** NF-e de anulação cancelada na Sefaz — libera uma nova anulação para a nota original. */
  CANCELLED
}
