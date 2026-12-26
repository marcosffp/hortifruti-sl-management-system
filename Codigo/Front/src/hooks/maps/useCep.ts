"use client";

import { useCallback, useState } from "react";
import { cepService } from "@/services/maps/cepService";
import { getErrorMessage } from "@/types/common/errorType";
import { isAbortError } from "@/utils/common/httpError";
import { useLatestQuery } from "../common/useLatestQuery";

export function useCep() {
  const [error, setError] = useState<string | null>(null);
  const { query, isFetching } = useLatestQuery();

  // Duas consultas de CEP em sequência: só a última devolve endereço; a antiga rejeita com
  // `AbortError` (quem chama ignora), em vez de sobrescrever o endereço com o CEP anterior.
  const consultarCep = useCallback(
    (cep: string) =>
      query("cep", (signal) => cepService.consultarCep(cep, signal), {
        onStart: () => setError(null),
        onError: (err) => {
          if (!isAbortError(err)) setError(getErrorMessage(err));
        },
      }),
    [query],
  );

  return { consultarCep, isLoading: isFetching, error };
}
