"use client";

import { useCallback } from "react";
import { billetService } from "@/services/billet/billetService";
import type {
  BilletFilters,
  BilletResponse,
  OpenBilletResponse,
} from "@/types/billet/billetType";
import { downloadBlob } from "@/utils/common/fileDownload";
import { getFirstName, toFilenameSafe } from "@/utils/common/filenameUtils";
import { useOperationTracker } from "../operation/useOperationTracker";

interface DownloadBilletOptions {
  clientName?: string | null;
  useStandardFileName?: boolean;
}

function buildBilletFilename(
  number: string,
  options?: DownloadBilletOptions,
): string {
  if (options?.useStandardFileName && options.clientName) {
    return `BOLETO_${toFilenameSafe(getFirstName(options.clientName))}.pdf`;
  }
  return `BOL-${number}.pdf`;
}

export function useBillet() {
  const { isLoading, error, track } = useOperationTracker();

  const downloadBillet = useCallback(
    async (
      blob: Blob,
      _combinedScoreId: number,
      number: string,
      options?: DownloadBilletOptions,
    ) => {
      downloadBlob(blob, buildBilletFilename(number, options));
    },
    [],
  );

  // Não baixa automaticamente: o modal de resultado oferece o download/visualização.
  const generateBillet = useCallback(
    (combinedScoreId: number, number: string, dueDate?: string) =>
      track(() =>
        billetService.generateBillet(combinedScoreId, number, dueDate),
      ),
    [track],
  );

  const getBilletInfo = useCallback(
    (combinedScoreId: number): Promise<BilletResponse | null> =>
      track(() => billetService.fetchBilletInfo(combinedScoreId)).catch(
        () => null,
      ),
    [track],
  );

  const getClientBillets = useCallback(
    (clientId: number, filters?: BilletFilters) =>
      track(() => billetService.getClientBillets(clientId, filters)),
    [track],
  );

  const getOpenBillets = useCallback(
    (): Promise<OpenBilletResponse[]> =>
      track(() => billetService.getOpenBillets()),
    [track],
  );

  const issueCopy = useCallback(
    (combinedScoreId: number): Promise<Blob> =>
      track(() => billetService.issueCopy(combinedScoreId)),
    [track],
  );

  const downloadStoredBillet = useCallback(
    (combinedScoreId: number): Promise<Blob> =>
      track(() => billetService.downloadStoredBillet(combinedScoreId)),
    [track],
  );

  const cancelBillet = useCallback(
    (combinedScoreId: number) =>
      track(() => billetService.cancelBillet(combinedScoreId)),
    [track],
  );

  const cancelBilletByNumber = useCallback(
    (nossoNumero: string) =>
      track(() => billetService.cancelBilletByNumber(nossoNumero)),
    [track],
  );

  const markBilletAsPaid = useCallback(
    (combinedScoreId: number) =>
      track(() => billetService.markBilletAsPaid(combinedScoreId)),
    [track],
  );

  return {
    downloadBillet,
    generateBillet,
    getBilletInfo,
    getClientBillets,
    getOpenBillets,
    issueCopy,
    downloadStoredBillet,
    cancelBillet,
    cancelBilletByNumber,
    markBilletAsPaid,
    isLoading,
    error,
  };
}
