package com.hortifruti.sl.hortifruti.exception.purchase;

/**
 * A emissão do boleto terminou SEM que se possa afirmar que o boleto não existe no Sicoob: ou ele
 * foi emitido e o registro local falhou, ou a resposta se perdeu e a consulta não decidiu. Quem
 * chama NÃO deve compensar (ex.: cancelar a NF vinculada) nem reemitir — a conciliação de {@code
 * ExternalOperation} decide. É uma {@link CombinedScoreException} para manter o contrato anterior.
 */
public class BilletMayExistException extends CombinedScoreException {

  public BilletMayExistException(String message, Throwable cause) {
    super(message, cause);
  }
}
