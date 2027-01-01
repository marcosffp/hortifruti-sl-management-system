"use client";

import { useCallback, useEffect, useState } from "react";
import {
  type BankBalance,
  bankBalanceService,
} from "@/services/finance/bankBalanceService";
import { getErrorMessage } from "@/types/common/errorType";
import { isAbortError } from "@/utils/common/httpError";
import { useLatestQuery } from "../common/useLatestQuery";

export function useBankBalance() {
  const [balance, setBalance] = useState<BankBalance | null>(null);
  const [error, setError] = useState<string | null>(null);
  const { query, isFetching } = useLatestQuery();

  // "A última vence": o `refetch` do botão cancela a consulta da montagem (e vice-versa), e uma
  // resposta antiga nunca sobrescreve o saldo mais recente. Desmontar cancela a consulta em curso,
  // liberando a conexão (ver "priority: low" em bankBalanceService).
  const fetchBalance = useCallback(async () => {
    try {
      const data = await query(
        "balance",
        (signal) => bankBalanceService.getSaldoDisponivel(signal),
        { onStart: () => setError(null) },
      );
      setBalance(data);
    } catch (err) {
      if (isAbortError(err)) return;
      setError(getErrorMessage(err));
    }
  }, [query]);

  useEffect(() => {
    void fetchBalance();
  }, [fetchBalance]);

  return { balance, isLoading: isFetching, error, refetch: fetchBalance };
}
