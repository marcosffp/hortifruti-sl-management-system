"use client";

import { useCallback, useState } from "react";
import { getErrorMessage } from "@/types/common/errorType";
import { isAbortError } from "@/utils/common/httpError";

/**
 * Estado de loading/erro para um conjunto de operações assíncronas de um hook.
 *
 * - `isLoading` vem de um CONTADOR: duas operações simultâneas não se atrapalham (a primeira a
 *   terminar não apaga o loading da outra, como acontecia com um booleano compartilhado).
 * - `track` tem identidade ESTÁVEL (`useCallback` sem dependências), então os callbacks dos hooks
 *   que o usam também são estáveis e podem entrar em dependências de `useEffect` sem disparar
 *   consultas repetidas.
 * - Cancelamento intencional (`AbortError`) não vira mensagem de erro.
 */
export function useOperationTracker() {
  const [pending, setPending] = useState(0);
  const [error, setError] = useState<string | null>(null);

  const track = useCallback(async <T>(run: () => Promise<T>): Promise<T> => {
    setPending((n) => n + 1);
    setError(null);
    try {
      return await run();
    } catch (err) {
      if (!isAbortError(err)) setError(getErrorMessage(err));
      throw err;
    } finally {
      setPending((n) => n - 1);
    }
  }, []);

  return { isLoading: pending > 0, error, track };
}
