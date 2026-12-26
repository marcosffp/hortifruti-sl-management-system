"use client";

import { useCallback } from "react";
import { purchaseService } from "@/services/purchase/purchaseService";
import type {
  InvoiceProductUpdate,
  ManualPurchaseItemRequest,
  ManualPurchaseRequest,
} from "@/types/purchase/purchaseType";
import { useOperationTracker } from "../operation/useOperationTracker";

export function usePurchase() {
  const { isLoading, error, track } = useOperationTracker();

  const run = track;

  const createManualPurchase = useCallback(
    (payload: ManualPurchaseRequest) =>
      run(() => purchaseService.createManualPurchase(payload)),
    [run],
  );

  const fetchPurchaseFiles = useCallback(
    (clientId: number, page = 0, size = 10) =>
      run(() => purchaseService.fetchPurchaseFiles(clientId, page, size)),
    [run],
  );

  const deletePurchaseFile = useCallback(
    (fileId: number) => run(() => purchaseService.deletePurchaseFile(fileId)),
    [run],
  );

  const fetchInvoiceProducts = useCallback(
    (purchaseId: number) =>
      run(() => purchaseService.fetchInvoiceProducts(purchaseId)),
    [run],
  );

  const addInvoiceProduct = useCallback(
    (purchaseId: number, item: ManualPurchaseItemRequest) =>
      run(() => purchaseService.addInvoiceProduct(purchaseId, item)),
    [run],
  );

  const duplicatePurchase = useCallback(
    (purchaseId: number) =>
      run(() => purchaseService.duplicatePurchase(purchaseId)),
    [run],
  );

  const updatePurchaseDate = useCallback(
    (purchaseId: number, purchaseDate: string) =>
      run(() => purchaseService.updatePurchaseDate(purchaseId, purchaseDate)),
    [run],
  );

  const changePurchaseClient = useCallback(
    (purchaseId: number, newClientId: number) =>
      run(() => purchaseService.changePurchaseClient(purchaseId, newClientId)),
    [run],
  );

  const updateInvoiceProduct = useCallback(
    (id: number, update: InvoiceProductUpdate) =>
      run(() => purchaseService.updateInvoiceProduct(id, update)),
    [run],
  );

  const deleteInvoiceProduct = useCallback(
    (productId: number) =>
      run(() => purchaseService.deleteInvoiceProduct(productId)),
    [run],
  );

  const fetchPurchaseImage = useCallback(
    (purchaseId: number) =>
      run(() => purchaseService.fetchPurchaseImage(purchaseId)),
    [run],
  );

  return {
    createManualPurchase,
    fetchPurchaseFiles,
    deletePurchaseFile,
    duplicatePurchase,
    fetchInvoiceProducts,
    addInvoiceProduct,
    updateInvoiceProduct,
    updatePurchaseDate,
    changePurchaseClient,
    deleteInvoiceProduct,
    fetchPurchaseImage,
    isLoading,
    error,
  };
}
