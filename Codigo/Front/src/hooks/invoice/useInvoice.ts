"use client";

import { useCallback } from "react";
import { invoiceService } from "@/services/invoice/invoiceService";
import type {
  InvoiceResponseGet,
  InvoiceWithBilletResult,
  OpenInvoiceResponse,
} from "@/types/invoice/invoiceType";
import { useOperationTracker } from "../operation/useOperationTracker";

export function useInvoice() {
  const { isLoading, error, track } = useOperationTracker();

  const generateInvoice = useCallback(
    (combinedScoreId: number, dadosAdicionais?: string) =>
      track(() =>
        invoiceService.generateInvoice(combinedScoreId, dadosAdicionais),
      ),
    [track],
  );

  const getInvoiceInfo = useCallback(
    (ref: string): Promise<InvoiceResponseGet> =>
      track(() => invoiceService.fetchInvoiceInfo(ref)),
    [track],
  );

  const getDanfe = useCallback(
    (ref: string): Promise<Blob> =>
      track(() => invoiceService.downloadDanfe(ref)),
    [track],
  );

  const getXml = useCallback(
    (ref: string): Promise<Blob> =>
      track(() => invoiceService.downloadXml(ref)),
    [track],
  );

  const generateInvoiceWithBillet = useCallback(
    (
      combinedScoreId: number,
      dadosAdicionais?: string,
      dueDate?: string,
    ): Promise<InvoiceWithBilletResult> =>
      track(() =>
        invoiceService.issueInvoiceAndBillet(
          combinedScoreId,
          dadosAdicionais,
          dueDate,
        ),
      ),
    [track],
  );

  const getOpenInvoiceOnly = useCallback(
    (): Promise<OpenInvoiceResponse[]> =>
      track(() => invoiceService.getOpenInvoiceOnly()),
    [track],
  );

  const reconcileInvoiceStatus = useCallback(
    (combinedScoreId: number) =>
      track(() => invoiceService.reconcileInvoiceStatus(combinedScoreId)),
    [track],
  );

  const cancelInvoice = useCallback(
    (ref: string) => track(() => invoiceService.cancelInvoice(ref)),
    [track],
  );

  const annulInvoice = useCallback(
    (ref: string) => track(() => invoiceService.annulInvoice(ref)),
    [track],
  );

  return {
    annulInvoice,
    generateInvoice,
    generateInvoiceWithBillet,
    getInvoiceInfo,
    getDanfe,
    getXml,
    getOpenInvoiceOnly,
    cancelInvoice,
    reconcileInvoiceStatus,
    isLoading,
    error,
  };
}
