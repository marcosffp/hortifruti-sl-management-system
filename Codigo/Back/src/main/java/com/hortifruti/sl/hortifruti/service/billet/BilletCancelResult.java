package com.hortifruti.sl.hortifruti.service.billet;

/**
 * Desfecho da baixa de um boleto, sem tipos HTTP. O controller traduz cada desfecho no MESMO status
 * HTTP de antes: {@link Outcome#BAIXA_ACEITA_COM_CORPO} → 200, {@link Outcome#BAIXADO} → 204 e
 * {@link Outcome#EM_PROCESSO_DE_BAIXA_OU_LIQUIDACAO} → 409 (com {@code message}).
 */
public record BilletCancelResult(Outcome outcome, String message) {

  public enum Outcome {
    /** Sicoob respondeu 2xx com corpo; a situação real é confirmada pela conciliação. */
    BAIXA_ACEITA_COM_CORPO,
    /** Sicoob baixou o boleto (2xx sem corpo). */
    BAIXADO,
    /** Sicoob recusou: o título já está em processo de baixa/liquidação (conflito). */
    EM_PROCESSO_DE_BAIXA_OU_LIQUIDACAO
  }

  public boolean baixado() {
    return outcome != Outcome.EM_PROCESSO_DE_BAIXA_OU_LIQUIDACAO;
  }
}
