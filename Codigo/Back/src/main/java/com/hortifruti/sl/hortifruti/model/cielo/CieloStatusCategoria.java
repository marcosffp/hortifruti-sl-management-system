package com.hortifruti.sl.hortifruti.model.cielo;

public enum CieloStatusCategoria {
  APROVADA,
  RECUSADA,
  CANCELADA,
  OUTRO;

  /** Tolerante: status desconhecido vira {@link #OUTRO}, nunca derruba o envio. */
  public static CieloStatusCategoria classificar(String status) {
    String n = CieloFormaCategoria.normalizar(status);
    if (n.equals("aprovada")) {
      return APROVADA;
    }
    if (n.equals("nao aprovada")) {
      return RECUSADA;
    }
    if (n.contains("cancelad") || n.contains("desfeit") || n.contains("contestad")) {
      return CANCELADA;
    }
    return OUTRO;
  }
}
