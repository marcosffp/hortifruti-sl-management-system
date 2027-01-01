package com.hortifruti.sl.hortifruti.model.operation;

/** Operação com efeito num sistema externo, rastreada por {@link ExternalOperation}. */
public enum ExternalOperationType {
  /** Emissão de NF-e na Focus NFe. {@code externalRef} = ref gerada localmente. */
  NFE_ISSUE,
  /** Cancelamento de NF-e na Focus NFe. {@code externalRef} = ref da nota. */
  NFE_CANCEL,
  /** Emissão de boleto no Sicoob. {@code externalRef} = seuNumero. */
  BILLET_ISSUE,
  /** Baixa (cancelamento) de boleto no Sicoob. {@code externalRef} = nosso número. */
  BILLET_CANCEL
}
