"use client";

import { useCallback } from "react";
import type {
  BulkNotificationRequest,
  BulkNotificationResponse,
} from "@/services/notification/bulkNotificationService";
import { getErrorMessage } from "@/types/common/errorType";
import type {
  Cliente,
  DestinatariosContabilidade,
  TipoDestinatario,
} from "@/types/notification/notificacoesTypes";
import { isOutcomeUncertain } from "@/utils/common/httpError";
import { logError } from "@/utils/common/logger";
import {
  showError,
  showErrorWithLink,
  showInfo,
  showSuccess,
  showWarning,
} from "@/utils/common/toastUtils";
import {
  describeBulkFeedback,
  resolveBulkUiAction,
} from "@/utils/notification/bulkNotificationFeedback";
import { clearDraft } from "@/utils/notification/notificationDraft";
import { validarFormulario } from "@/utils/notification/notificationValidation";
import { useBulkSendOperation } from "../operation/useBulkSendOperation";

interface UseBulkNotificationSendParams {
  arquivos: File[];
  canaisEnvio: { email: boolean; whatsapp: boolean };
  clientes: Cliente[];
  tipoDestinatario: TipoDestinatario;
  mensagemPersonalizada: string;
  cardValue: number;
  cashValue: number;
  destinatariosContabilidade: DestinatariosContabilidade;
  onSuccess: () => void;
}

export function useBulkNotificationSend({
  arquivos,
  canaisEnvio,
  clientes,
  tipoDestinatario,
  mensagemPersonalizada,
  cardValue,
  cashValue,
  destinatariosContabilidade,
  onSuccess,
}: UseBulkNotificationSendParams) {
  const operation = useBulkSendOperation();

  const nameOf = useCallback(
    (recipient: string, clientId?: number) =>
      clientes.find((c) => c.id === clientId)?.nome ?? recipient,
    [clientes],
  );

  /** Toasts de um resultado (envio ou verificação) e conclusão do formulário. */
  const report = useCallback(
    (response: BulkNotificationResponse) => {
      const feedback = describeBulkFeedback(response, nameOf);
      const action = resolveBulkUiAction(response);

      if (action === "authorization" && response.authorizationUrl) {
        showErrorWithLink(response.message, response.authorizationUrl);
      } else if (action === "uncertain") {
        // Resultado incerto: nem sucesso nem falha. Mantém o formulário (sem limpar o rascunho nem
        // fechar) para o usuário verificar antes de enviar de novo e não duplicar mensagens.
        showWarning(feedback.uncertain ?? response.message);
        if (response.totalSent > 0) {
          showSuccess(
            `${response.totalSent} notificação(ões) enviada(s) com sucesso`,
          );
        }
      } else if (action === "success") {
        showSuccess(response.message);
        clearDraft();
        onSuccess();
      } else {
        showError(response.message);
      }

      if (feedback.failed) showError(feedback.failed);
      if (feedback.partialDelivery) showWarning(feedback.partialDelivery);
      if (feedback.notAttempted) showWarning(feedback.notAttempted);
    },
    [nameOf, onSuccess],
  );

  const handleEnviar = async () => {
    if (operation.sending) return; // clique duplo
    if (operation.pending) {
      // Há envio sem confirmação: nunca reenviar às cegas. Verifica o estado real primeiro.
      showWarning(
        "Existe um envio sem confirmação. Verificando o estado antes de enviar novamente…",
      );
      await verificar();
      return;
    }
    if (
      !validarFormulario(
        arquivos,
        canaisEnvio,
        tipoDestinatario,
        clientes,
        destinatariosContabilidade,
      )
    ) {
      return;
    }

    try {
      const clientesSelecionados = clientes.filter((c) => c.selecionado);
      const clientIds =
        tipoDestinatario === "clientes"
          ? clientesSelecionados.map((c) => c.id)
          : [];

      const channels: string[] = [];
      if (canaisEnvio.email) channels.push("email");
      if (canaisEnvio.whatsapp) channels.push("whatsapp");

      const requestData: BulkNotificationRequest = {
        files: arquivos,
        clientIds,
        channels,
        destinationType: tipoDestinatario,
        customMessage: mensagemPersonalizada || undefined,
      };

      if (tipoDestinatario === "contabilidade") {
        if (cardValue > 0) requestData.cardValue = cardValue.toFixed(2);
        if (cashValue > 0) requestData.cashValue = cashValue.toFixed(2);
        if (canaisEnvio.email) {
          requestData.to = destinatariosContabilidade.para;
          requestData.cc = destinatariosContabilidade.cc;
          requestData.bcc = destinatariosContabilidade.cco;
          requestData.individual = destinatariosContabilidade.individual;
        }
      }

      const response = await operation.send(requestData);
      if (response) report(response);
    } catch (error) {
      // `getErrorMessage` distingue resultado incerto (nunca "tente novamente") de falha comum.
      if (isOutcomeUncertain(error)) {
        showWarning(getErrorMessage(error));
      } else {
        showError(`Erro ao enviar notificação: ${getErrorMessage(error)}`);
      }
      logError("Erro ao enviar:", error);
    }
  };

  /** Cancela o que ainda não foi processado; o resultado final chega pelo `handleEnviar`. */
  const cancelar = async () => {
    const outcome = await operation.cancel();
    if (outcome.confirmed) {
      showInfo(
        "Cancelamento confirmado: os destinatários ainda não processados não serão enviados. O que já foi enviado não pode ser retirado.",
      );
    } else if (outcome.error) {
      showWarning(
        `O envio foi interrompido neste navegador, mas o servidor não confirmou o cancelamento: ${getErrorMessage(outcome.error)}`,
      );
    }
  };

  const verificar = async () => {
    try {
      const outcome = await operation.verify();
      if (outcome) report(outcome.response);
    } catch (error) {
      showWarning(
        `Não foi possível consultar o estado do envio agora: ${getErrorMessage(error)}. O resultado continua sem confirmação.`,
      );
    }
  };

  return {
    enviando: operation.sending,
    progress: operation.progress,
    cancelRequested: operation.cancelRequested,
    pending: operation.pending,
    verifying: operation.verifying,
    nameOf,
    handleEnviar,
    cancelar,
    verificar,
    descartarIncerto: operation.acknowledge,
  };
}
