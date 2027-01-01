"use client";

import { useCallback } from "react";
import { combinedScoreService } from "@/services/purchase/combinedScoreService";
import type { CombinedScoreRequest } from "@/types/purchase/combinedScoreType";
import { useOperationTracker } from "../operation/useOperationTracker";

export function useCombinedScore() {
  const { isLoading, error, track } = useOperationTracker();

  const run = track;

  const fetchGroupedProducts = useCallback(
    (combinedScoreId: number) =>
      run(() => combinedScoreService.fetchGroupedProducts(combinedScoreId)),
    [run],
  );

  const fetchImages = useCallback(
    (combinedScoreId: number) =>
      run(() => combinedScoreService.fetchImages(combinedScoreId)),
    [run],
  );

  const downloadPhotosPdf = useCallback(
    (combinedScoreId: number) =>
      run(() => combinedScoreService.downloadPhotosPdf(combinedScoreId)),
    [run],
  );

  const createCombinedScore = useCallback(
    (request: CombinedScoreRequest) =>
      run(() => combinedScoreService.createCombinedScore(request)),
    [run],
  );

  const cancelGrouping = useCallback(
    (id: number) => run(() => combinedScoreService.cancelGrouping(id)),
    [run],
  );

  const changeGroupingClient = useCallback(
    (id: number, newClientId: number) =>
      run(() => combinedScoreService.changeGroupingClient(id, newClientId)),
    [run],
  );

  const recalculateGrouping = useCallback(
    (id: number) => run(() => combinedScoreService.recalculateGrouping(id)),
    [run],
  );

  const confirmPayment = useCallback(
    (id: number) => run(() => combinedScoreService.confirmPayment(id)),
    [run],
  );

  const cancelPayment = useCallback(
    (id: number) => run(() => combinedScoreService.cancelPayment(id)),
    [run],
  );

  const createWildcardBillet = useCallback(
    (clientId: number, value: number) =>
      run(() => combinedScoreService.createWildcardBillet(clientId, value)),
    [run],
  );

  return {
    fetchGroupedProducts,
    fetchImages,
    downloadPhotosPdf,
    createCombinedScore,
    cancelGrouping,
    changeGroupingClient,
    recalculateGrouping,
    confirmPayment,
    cancelPayment,
    createWildcardBillet,
    isLoading,
    error,
  };
}
