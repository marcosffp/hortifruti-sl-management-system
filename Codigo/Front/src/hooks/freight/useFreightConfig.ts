"use client";

import { useCallback } from "react";
import { freightService } from "@/services/freight/freightService";
import type { FreightConfigDTO } from "@/types/freight/freightType";
import { useOperationTracker } from "../operation/useOperationTracker";

export function useFreightConfig() {
  const { isLoading, error, track } = useOperationTracker();

  const getFreightConfig = useCallback(
    () => track(() => freightService.getFreightConfig()),
    [track],
  );

  // Escrita: nunca cancelada nem repetida; falha sem resposta chega como resultado incerto.
  const updateFreightConfig = useCallback(
    (config: Partial<FreightConfigDTO>) =>
      track(() => freightService.updateFreightConfig(config)),
    [track],
  );

  return { getFreightConfig, updateFreightConfig, isLoading, error };
}
