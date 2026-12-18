package com.hortifruti.sl.hortifruti.model.operation;

import java.util.EnumSet;
import java.util.Set;

/**
 * Máquina de estados de uma {@link ExternalOperation}. Vive ao lado — e não dentro — de {@code
 * Status} do agrupamento: o status do agrupamento descreve a situação de negócio (pendente, pago,
 * cancelado) e não ganhou estados novos.
 *
 * <pre>
 * STARTED ──► SUCCEEDED
 *    │  ╲──► FAILED              (sistema externo comprovadamente NÃO executou / rejeitou)
 *    │  ╲──► UNKNOWN             (erro de comunicação: pode ou não ter executado)
 *    │  ╲──► EXTERNAL_CONFIRMED  (externo executou, registro local falhou)
 * UNKNOWN ──► SUCCEEDED | FAILED | EXTERNAL_CONFIRMED   (reconciliação)
 * EXTERNAL_CONFIRMED ──► SUCCEEDED                       (reconciliação conclui o registro local)
 * </pre>
 */
public enum ExternalOperationStatus {
  /** Registrada (T1); a chamada externa ainda não tem desfecho conhecido. */
  STARTED,
  /** O sistema externo executou a operação, mas o registro local ainda não foi concluído. */
  EXTERNAL_CONFIRMED,
  /** Desfecho incerto (timeout, perda de resposta). Exige reconciliação; nunca repetir às cegas. */
  UNKNOWN,
  /** Concluída: externo e local consistentes. */
  SUCCEEDED,
  /** O sistema externo não executou (rejeição definitiva ou inexistência comprovada). */
  FAILED;

  private static final Set<ExternalOperationStatus> OPEN =
      EnumSet.of(STARTED, EXTERNAL_CONFIRMED, UNKNOWN);

  /** Operações abertas bloqueiam uma nova operação do mesmo tipo para o mesmo agrupamento. */
  public static Set<ExternalOperationStatus> open() {
    return OPEN;
  }

  public boolean isOpen() {
    return OPEN.contains(this);
  }
}
