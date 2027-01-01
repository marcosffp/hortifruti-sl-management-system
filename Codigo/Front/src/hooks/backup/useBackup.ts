"use client";

import { useCallback, useState } from "react";
import { backupService } from "@/services/backup/backupService";
import { getErrorMessage } from "@/types/common/errorType";
import { isAbortError } from "@/utils/common/httpError";
import { useLatestQuery } from "../common/useLatestQuery";
import { useOperationTracker } from "../operation/useOperationTracker";

export function useBackup() {
  const [error, setError] = useState<string | null>(null);
  const [lastMessage, setLastMessage] = useState<string | null>(null);
  const [authUrl, setAuthUrl] = useState<string | null>(null);
  const [storage, setStorage] = useState<{
    current: number;
    max: number;
    raw: string;
    percentage: number;
  } | null>(null);

  // Duas operações independentes, cada uma com o seu controle:
  // - consulta de armazenamento: "a última vence" (leitura, cancelável);
  // - backup: ESCRITA, contada à parte — nunca cancelada nem repetida.
  // `isLoading` é "qualquer uma em andamento": o fim do backup não apaga o loading da consulta
  // de armazenamento que ele mesmo dispara em seguida (antes, um booleano único fazia isso).
  const { query, isFetching } = useLatestQuery();
  const { isLoading: isBackingUp, track } = useOperationTracker();

  const refreshStorage = useCallback(async () => {
    setError(null);
    try {
      const s = await query("storage", (signal) =>
        backupService.getStorage(signal),
      );
      setStorage(s);
    } catch (e) {
      if (isAbortError(e)) return;
      setError(getErrorMessage(e));
    }
  }, [query]);

  const runBackup = useCallback(
    async (startDate?: string, endDate?: string) => {
      setError(null);
      setLastMessage(null);
      setAuthUrl(null);

      try {
        const res = await track(() =>
          backupService.startBackup(startDate, endDate),
        );
        setLastMessage(res.message);
        if (res.requiresAuth && res.authUrl) {
          setAuthUrl(res.authUrl);
        } else {
          void refreshStorage();
        }
      } catch (e) {
        // Sem resposta (timeout/rede): o backup PODE ter começado; `getErrorMessage` pede verificação.
        setError(getErrorMessage(e));
      }
    },
    [refreshStorage, track],
  );

  return {
    isLoading: isFetching || isBackingUp,
    error,
    storage,
    lastMessage,
    authUrl,
    refreshStorage,
    runBackup,
    setAuthUrl,
    setLastMessage,
  };
}
