"use client";

import { useCallback, useState } from "react";
import {
  type DashboardData,
  dashboardService,
  type GetDashboardDataParams,
} from "@/services/dashboard/dashboardService";
import { getErrorMessage } from "@/types/common/errorType";
import { logError } from "@/utils/common/logger";
import { useLatestQuery } from "../common/useLatestQuery";

export function useDashboard() {
  const [error, setError] = useState<string | null>(null);
  const { query, isFetching } = useLatestQuery();

  // Cancelada, substituída por uma consulta mais nova ou com a tela desmontada: devolve `null`
  // (não é erro). Só a consulta vigente entrega dados; o `signal` do chamador continua valendo.
  const getDashboardData = useCallback(
    async (params: GetDashboardDataParams): Promise<DashboardData | null> => {
      try {
        return await query(
          "dashboard",
          (signal) => dashboardService.getDashboardData({ ...params, signal }),
          {
            signal: params.signal,
            onStart: () => setError(null),
            onError: (err) => {
              setError(getErrorMessage(err));
              logError("Erro no hook useDashboard:", err);
            },
          },
        );
      } catch {
        // Cancelamento: sem dados e sem erro. Falha real: `onError` já registrou a mensagem.
        return null;
      }
    },
    [query],
  );

  return {
    isLoading: isFetching,
    error,
    getDashboardData,
  };
}
