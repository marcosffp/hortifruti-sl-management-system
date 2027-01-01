"use client";

import { useEffect, useRef } from "react";
import { bulkNotificationService } from "@/services/notification/bulkNotificationService";
import { getErrorMessage } from "@/types/common/errorType";
import { logError } from "@/utils/common/logger";
import { showError } from "@/utils/common/toastUtils";

/**
 * Pré-carrega os destinatários da contabilidade quando a tela precisa deles. Uma falha NÃO é lista
 * vazia: o usuário é avisado e a consulta é refeita da próxima vez que `enabled` voltar a ser
 * verdadeiro (ele pode trocar de aba e voltar). Depois de um sucesso, não consulta de novo.
 * Nada é preenchido quando a consulta falha.
 */
export function useAccountingRecipients(
  enabled: boolean,
  onLoaded: (emails: string[]) => void,
) {
  const loaded = useRef(false);
  const onLoadedRef = useRef(onLoaded);
  onLoadedRef.current = onLoaded;

  useEffect(() => {
    if (!enabled || loaded.current) return;

    let cancelled = false;
    bulkNotificationService
      .getAccountingRecipients()
      .then((emails) => {
        if (cancelled) return;
        loaded.current = true;
        onLoadedRef.current(emails);
      })
      .catch((error) => {
        if (cancelled) return;
        logError("Falha ao buscar destinatários da contabilidade:", error);
        showError(
          `Não foi possível carregar os destinatários da contabilidade: ${getErrorMessage(error)}`,
        );
      });

    return () => {
      cancelled = true;
    };
  }, [enabled]);
}
