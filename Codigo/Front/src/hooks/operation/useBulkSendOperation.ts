"use client";

import { useCallback, useRef, useState } from "react";
import {
  type BulkNotificationRequest,
  type BulkNotificationResponse,
  bulkNotificationService,
  clientRef,
  type RecipientResult,
  resultFromItem,
  summarize,
} from "@/services/notification/bulkNotificationService";
import {
  type OperationStatus,
  operationService,
} from "@/services/operation/operationService";
import { newOperationKey } from "@/utils/operation/idempotency";

/** Progresso REAL: só o que o envio já informou — nunca uma estimativa. */
export interface SendProgress {
  total: number;
  processed: number;
  sent: number;
  failed: number;
  uncertain: number;
  notAttempted: number;
}

/** Envio com resultado ainda não confirmado: a MESMA chave é usada para verificar depois. */
export interface PendingVerification {
  operationKey: string;
  results: RecipientResult[];
}

export interface CancelOutcome {
  /** O backend confirmou o cancelamento (devolveu o estado real). */
  confirmed: boolean;
  status?: OperationStatus;
  error?: unknown;
}

export interface VerifyOutcome {
  response: BulkNotificationResponse;
  status: OperationStatus;
}

const EMPTY: SendProgress = {
  total: 0,
  processed: 0,
  sent: 0,
  failed: 0,
  uncertain: 0,
  notAttempted: 0,
};

export function toProgress(
  results: RecipientResult[],
  total: number,
): SendProgress {
  const count = (o: RecipientResult["outcome"]) =>
    results.filter((r) => r.outcome === o).length;
  return {
    total,
    processed: results.length,
    sent: count("sent"),
    failed: count("failed"),
    uncertain: count("uncertain"),
    notAttempted: count("notAttempted"),
  };
}

/**
 * Ciclo de vida de UM envio com idempotência:
 *
 * - a chave nasce no clique e é reutilizada em toda tentativa/consulta (nunca é regerada);
 * - clique duplo enquanto envia é ignorado;
 * - enquanto houver resultado INCERTO sem verificação, novo envio é recusado (`blocked`);
 * - cancelar impede novos destinatários (local) e cancela o que está PENDING no servidor — o que já
 *   foi enviado ou está em processamento NÃO é desfeito, e o resultado dele é aguardado.
 */
export function useBulkSendOperation() {
  const [sending, setSending] = useState(false);
  const [progress, setProgress] = useState<SendProgress>(EMPTY);
  const [cancelRequested, setCancelRequested] = useState(false);
  const [pending, setPending] = useState<PendingVerification | null>(null);
  const [verifying, setVerifying] = useState(false);

  const sendingRef = useRef(false);
  const pendingRef = useRef<PendingVerification | null>(null);
  const keyRef = useRef<string | null>(null);
  const stopRef = useRef<AbortController | null>(null);
  const cancelRef = useRef(false);

  const updatePending = useCallback((next: PendingVerification | null) => {
    pendingRef.current = next;
    setPending(next);
  }, []);

  /** `null` = ignorado (já enviando ou há resultado incerto por verificar). */
  const send = useCallback(
    async (
      request: BulkNotificationRequest,
    ): Promise<BulkNotificationResponse | null> => {
      if (sendingRef.current || pendingRef.current) return null;
      sendingRef.current = true;
      cancelRef.current = false;

      const key = newOperationKey();
      keyRef.current = key;
      const stop = new AbortController();
      stopRef.current = stop;
      const total =
        request.destinationType === "clientes" ? request.clientIds.length : 1;

      setSending(true);
      setCancelRequested(false);
      setProgress({ ...EMPTY, total });
      try {
        if (request.destinationType === "clientes") {
          // Registro do lote: habilita cancelar e o progresso real. Falhar não impede o envio — o
          // backend cria a operação sob demanda no primeiro envio.
          await operationService
            .register(
              key,
              "NOTIFICATION_CLIENT",
              request.clientIds.map(clientRef),
            )
            .catch(() => undefined);
        }

        const response = await bulkNotificationService.sendBulkNotifications(
          request,
          {
            operationKey: key,
            stopSignal: stop.signal,
            onProgress: (results, count) =>
              setProgress(toProgress(results, count)),
          },
        );
        setProgress(toProgress(response.results, total));
        if (response.totalUncertain > 0) {
          updatePending({ operationKey: key, results: response.results });
        }
        return response;
      } finally {
        sendingRef.current = false;
        setSending(false);
      }
    },
    [updatePending],
  );

  const cancel = useCallback(async (): Promise<CancelOutcome> => {
    const key = keyRef.current;
    if (!sendingRef.current || cancelRef.current || !key) {
      return { confirmed: false };
    }
    cancelRef.current = true;
    setCancelRequested(true);
    // Nenhum destinatário novo sai a partir daqui; o que já foi enviado fica como está.
    stopRef.current?.abort();
    try {
      const status = await operationService.cancel(key);
      return { confirmed: true, status };
    } catch (error) {
      return { confirmed: false, error };
    }
  }, []);

  /** Consulta o estado real dos envios incertos (nunca reenvia). */
  const verify = useCallback(async (): Promise<VerifyOutcome | null> => {
    const current = pendingRef.current;
    if (!current) return null;
    setVerifying(true);
    try {
      const status = await operationService.status(current.operationKey);
      const results = current.results.map((r) => {
        if (r.outcome !== "uncertain") return r;
        const ref =
          r.clientId !== undefined ? clientRef(r.clientId) : "accounting";
        const item = status.items.find((i) => i.recipient === ref);
        if (
          !item ||
          item.status === "PENDING" ||
          item.status === "PROCESSING"
        ) {
          return r; // ainda sem desfecho: continua incerto
        }
        return resultFromItem(item, {
          recipient: r.recipient,
          clientId: r.clientId,
        });
      });
      const response = summarize(results);
      updatePending(
        response.totalUncertain > 0
          ? { operationKey: current.operationKey, results }
          : null,
      );
      return { response, status };
    } finally {
      setVerifying(false);
    }
  }, [updatePending]);

  /** O usuário confirma que verificou por fora: libera um NOVO envio (nova chave). */
  const acknowledge = useCallback(() => updatePending(null), [updatePending]);

  return {
    sending,
    progress,
    cancelRequested,
    pending,
    verifying,
    send,
    cancel,
    verify,
    acknowledge,
  };
}
