package com.hortifruti.sl.hortifruti.service.cielo;

public enum CieloArquivoTipo {
  /** "Detalhado de vendas Cielo" (histórico). */
  HISTORICO,
  /** "Detalhado de vendas" do dia de hoje. */
  HOJE,
  /** "Consolidado de vendas Cielo" (resumo por dia) — rejeitado. */
  RESUMO,
  DESCONHECIDO
}
