"use client";

import { useCallback } from "react";
import { fiscalProductService } from "@/services/product/fiscalProductService";
import { useOperationTracker } from "../operation/useOperationTracker";

export function useFiscalProduct() {
  const { isLoading, error, track } = useOperationTracker();

  const getFiscalProducts = useCallback(
    () => track(() => fiscalProductService.getFiscalProducts()),
    [track],
  );

  return { getFiscalProducts, isLoading, error };
}
