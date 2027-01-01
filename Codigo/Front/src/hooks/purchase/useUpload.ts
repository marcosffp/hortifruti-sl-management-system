"use client";

import { useCallback, useState } from "react";
import { purchaseService } from "@/services/purchase/purchaseService";
import { getErrorMessage } from "@/types/common/errorType";
import { validarArquivos } from "@/utils/common/validationUtils";
import { useOperationTracker } from "../operation/useOperationTracker";

export function useUpload() {
  const { isLoading, track } = useOperationTracker();
  const [error, setError] = useState<string | null>(null);

  const validateFiles = (selectedFiles: File[]): File[] => {
    setError(null);
    const result = validarArquivos(selectedFiles);
    if (typeof result === "string") {
      setError(result);
      return [];
    }
    return result;
  };

  const formatFileSize = (bytes: number): string => {
    if (bytes < 1024) return `${bytes} B`;
    else if (bytes < 1048576) return `${(bytes / 1024).toFixed(1)} KB`;
    else return `${(bytes / 1048576).toFixed(1)} MB`;
  };

  // Upload é ESCRITA: se a resposta se perder, o servidor pode ter processado os arquivos. A
  // mensagem (`getErrorMessage`) pede verificação antes de enviar de novo; nunca há reenvio automático.
  const processFiles = useCallback(
    async (files: File[]) => {
      setError(null);
      try {
        return await track(async () => {
          if (files.some((file) => file.size > 10 * 1024 * 1024)) {
            throw new Error("Um ou mais arquivos excedem o limite de 10MB.");
          }
          return purchaseService.uploadPurchases(files);
        });
      } catch (err) {
        setError(getErrorMessage(err));
        throw err;
      }
    },
    [track],
  );

  return {
    isLoading,
    error,
    processFiles,
    formatFileSize,
    validateFiles,
  };
}
