"use client";

import { useCallback } from "react";
import { clientService } from "@/services/purchase/clientService";
import { useOperationTracker } from "../operation/useOperationTracker";

export function useClient() {
  const { isLoading, error, track } = useOperationTracker();

  // As funções são estáveis (`useCallback` + `track` estável): componentes que usam
  // getClientById como dependência de useEffect (ex.: CombinedScoresCards) não reexecutam a
  // consulta a cada render. O loading é um contador: operações simultâneas não se atropelam.
  const getClientById = useCallback(
    (clientId: number) => track(() => clientService.getClientById(clientId)),
    [track],
  );

  const getClientSummary = useCallback(
    (clientId: number) => track(() => clientService.getClientSummary(clientId)),
    [track],
  );

  const getAllClientsForSelection = useCallback(
    () => track(() => clientService.getAllClientsForSelection()),
    [track],
  );

  return {
    getClientById,
    getClientSummary,
    getAllClientsForSelection,
    isLoading,
    error,
  };
}
