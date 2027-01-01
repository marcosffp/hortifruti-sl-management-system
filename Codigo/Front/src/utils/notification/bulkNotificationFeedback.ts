import type { BulkNotificationResponse } from "@/services/notification/bulkNotificationService";

/**
 * Textos para o usuário a partir do resultado de um envio em lote. Cada categoria é dita pelo que é:
 * falha CONFIRMADA, resultado INCERTO (pode ter sido enviado) e não tentado (nada foi enviado).
 * Resultado incerto nunca é descrito como falha nem como sucesso, e nunca convida a reenviar.
 */
export interface BulkFeedback {
  /** Aviso de resultado incerto (`undefined` se não houve). */
  uncertain?: string;
  /** Falhas confirmadas (`undefined` se não houve). */
  failed?: string;
  /** Destinatários não tentados porque o envio foi interrompido. */
  notAttempted?: string;
  /** Envio parcial: algum canal foi entregue mesmo com falha em outro. */
  partialDelivery?: string;
}

export function describeBulkFeedback(
  response: BulkNotificationResponse,
  nameOf: (recipient: string, clientId?: number) => string = (r) => r,
): BulkFeedback {
  const feedback: BulkFeedback = {};
  const names = (outcome: "uncertain" | "failed" | "notAttempted") =>
    response.results
      .filter((r) => r.outcome === outcome)
      .map((r) => nameOf(r.recipient, r.clientId))
      .join(", ");

  if (response.totalUncertain > 0) {
    feedback.uncertain =
      `Não foi possível confirmar o envio para: ${names("uncertain")}. ` +
      "Pode ter sido entregue. Verifique com o destinatário (ou no histórico de envios) antes de tentar novamente, para não duplicar a mensagem.";
  }
  if (response.totalFailed > 0) {
    feedback.failed = `Falha confirmada ao enviar para: ${names("failed")}`;
  }
  if (response.notAttemptedRecipients.length > 0) {
    feedback.notAttempted = `Não enviado (envio interrompido): ${names("notAttempted")}`;
  }

  const partial = response.results.filter(
    (r) => r.outcome === "failed" && (r.deliveredChannels?.length ?? 0) > 0,
  );
  if (partial.length > 0) {
    feedback.partialDelivery = partial
      .map(
        (r) =>
          `${nameOf(r.recipient, r.clientId)}: já entregue por ${r.deliveredChannels?.join(" e ")}; não reenvie por esse canal`,
      )
      .join("; ");
  }
  return feedback;
}

/**
 * Decisão ÚNICA de apresentação para um envio em lote (usada pela tela de notificações e pelo modal
 * de documentos do agrupamento):
 * - `authorization`: reautorizar o provedor de e-mail (link);
 * - `uncertain`: algum envio sem confirmação — manter o formulário aberto e pedir verificação;
 * - `success`: ao menos um envio confirmado e nenhuma dúvida — concluir o formulário;
 * - `failure`: nada enviado.
 * Resultado incerto vence o sucesso: não se conclui um formulário quando há envio por confirmar.
 */
export type BulkUiAction =
  | "authorization"
  | "uncertain"
  | "success"
  | "failure";

export function resolveBulkUiAction(
  response: BulkNotificationResponse,
): BulkUiAction {
  if (response.authorizationUrl) return "authorization";
  if (response.totalUncertain > 0) return "uncertain";
  if (response.success) return "success";
  return "failure";
}
