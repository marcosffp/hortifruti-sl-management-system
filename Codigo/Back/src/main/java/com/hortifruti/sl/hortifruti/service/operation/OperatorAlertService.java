package com.hortifruti.sl.hortifruti.service.operation;

/**
 * Porta de alerta ATIVO aos gestores sobre situações fiscais/financeiras que exigem atenção humana
 * (NF mantida sem boleto; operação externa sem desfecho após várias conciliações). Implementação
 * por e-mail em {@code service.notification.EmailOperatorAlertService}. É interface (e não o
 * serviço de e-mail direto) para que {@code operation}/{@code invoice}/{@code billet} não dependam
 * do pacote {@code notification}, que participa de ciclos de pacote preexistentes — a dependência
 * aponta de {@code notification} para cá, nunca o contrário. Implementações nunca propagam exceção.
 */
public interface OperatorAlertService {

  /** NF emitida e mantida porque o boleto pode existir (política H-03). */
  void invoiceKeptWithoutBillet(Long combinedScoreId, String invoiceRef, String reason);

  /** Operação externa que continua sem desfecho depois de várias conciliações. */
  void operationStuck(Long operationId, String type, String externalRef, int attempts);
}
