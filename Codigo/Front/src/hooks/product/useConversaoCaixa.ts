"use client";

import { useCallback, useState } from "react";
import { conversaoCaixaService } from "@/services/product/conversaoCaixaService";
import type { ConversaoCaixaImportResponse } from "@/types/product/conversaoCaixaType";
import { useOperationTracker } from "../operation/useOperationTracker";

export function useConversaoCaixa() {
  const { isLoading, track } = useOperationTracker();
  const [resultado, setResultado] =
    useState<ConversaoCaixaImportResponse | null>(null);

  const importar = useCallback(
    (file: File): Promise<ConversaoCaixaImportResponse> =>
      track(async () => {
        const resposta = await conversaoCaixaService.importar(file);
        setResultado(resposta);
        return resposta;
      }),
    [track],
  );

  return { isLoading, resultado, importar };
}
