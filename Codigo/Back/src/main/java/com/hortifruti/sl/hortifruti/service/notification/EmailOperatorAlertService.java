package com.hortifruti.sl.hortifruti.service.notification;

import com.hortifruti.sl.hortifruti.service.notification.email.EmailRecipients;
import com.hortifruti.sl.hortifruti.service.notification.email.EmailService;
import com.hortifruti.sl.hortifruti.service.operation.OperatorAlertService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * Alerta ATIVO aos gestores sobre situações fiscais/financeiras que exigem atenção humana (NF
 * mantida sem boleto; operação externa sem desfecho após várias conciliações). Sempre registra em
 * {@code ERROR}; o e-mail vai para o mesmo grupo do alerta de armazenamento ({@code
 * overdue.notification.emails}) e é best-effort — nunca propaga exceção nem altera o fluxo que
 * alertou. Complementa (não substitui) a visão passiva: a aba "NF sem Boleto" e {@code GET
 * /external-operations}.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class EmailOperatorAlertService implements OperatorAlertService {

  private final EmailService emailService;

  @Value("${overdue.notification.emails:}")
  private String managerEmails;

  /** NF emitida e mantida porque o boleto pode existir (política H-03). */
  @Override
  public void invoiceKeptWithoutBillet(Long combinedScoreId, String invoiceRef, String reason) {
    send(
        "ALERTA: nota fiscal mantida sem boleto confirmado (agrupamento " + combinedScoreId + ")",
        "A nota fiscal ref "
            + invoiceRef
            + " do agrupamento "
            + combinedScoreId
            + " foi emitida e MANTIDA, mas o boleto vinculado pode ter sido emitido no Sicoob ou"
            + " está com resultado incerto ("
            + reason
            + ").\n\nO sistema concilia automaticamente. NÃO emita outra nota nem outro boleto"
            + " para este agrupamento. Acompanhe em Operações Externas; se a conciliação confirmar"
            + " que o boleto não existe, gere-o pela aba 'NF sem Boleto'.");
  }

  /** Operação externa que continua sem desfecho depois de várias conciliações. */
  @Override
  public void operationStuck(Long operationId, String type, String externalRef, int attempts) {
    send(
        "ALERTA: operação externa sem desfecho (" + type + " #" + operationId + ")",
        "A operação "
            + operationId
            + " ("
            + type
            + ", ref "
            + externalRef
            + ") segue sem desfecho após "
            + attempts
            + " tentativas de conciliação. Verifique a integração e, se confirmar que o sistema"
            + " externo NÃO executou a operação, encerre-a manualmente em Operações Externas.");
  }

  private void send(String subject, String body) {
    log.error("[OperatorAlert] {} — {}", subject, body);
    try {
      if (managerEmails == null || managerEmails.isBlank()) {
        log.warn("[OperatorAlert] Nenhum e-mail de gestão configurado; alerta só no log");
        return;
      }
      if (!emailService.sendEmail(EmailRecipients.of(managerEmails), subject, body, null, null)) {
        log.warn("[OperatorAlert] Provedor de e-mail recusou o envio do alerta");
      }
    } catch (Exception e) {
      log.warn("[OperatorAlert] Falha ao enviar o alerta por e-mail: {}", e.getMessage());
    }
  }
}
