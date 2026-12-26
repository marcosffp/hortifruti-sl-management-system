"use client";

import { useCallback, useMemo, useState } from "react";
import {
  type TransactionRequest,
  type TransactionResponse,
  transactionService,
} from "@/services/finance/transactionService";
import { getErrorMessage } from "@/types/common/errorType";
import type { Page } from "@/types/common/PagesType";
import { currentMonthYearSaoPaulo } from "@/utils/common/dateUtils";
import { downloadBlob, MIME_TYPES } from "@/utils/common/fileDownload";
import { useLatestQuery } from "../common/useLatestQuery";

type QueryKey = "list" | "revenue" | "expenses" | "balance" | "categories";

function getPreviousMonth() {
  const current = currentMonthYearSaoPaulo();
  let month = current.month - 1; // mês anterior (1-12)
  let year = current.year;
  if (month === 0) {
    month = 12;
    year -= 1;
  }
  return { month: month.toString().padStart(2, "0"), year };
}

/**
 * Operações de lançamentos com ciclo de vida previsível:
 *
 * - CONSULTAS (listar, totais, categorias) seguem "a última vence": uma nova chamada da MESMA
 *   consulta cancela a anterior, e uma resposta antiga nunca chega a quem chamou — a promessa
 *   rejeita com `AbortError` (use `isAbortError` e ignore). Todas são canceladas ao desmontar.
 *   Para consultas compostas (ex.: três totais), dispare-as juntas (`Promise.all`): assim a
 *   chamada antiga é substituída por inteiro, sem uma consulta velha cancelar uma nova.
 * - ESCRITAS (editar, excluir) e EXPORTAÇÕES nunca são canceladas: a operação pode já ter sido
 *   processada no backend, e abandonar a espera esconderia o resultado. Falha sem resposta
 *   chega como resultado incerto (ver `getErrorMessage`).
 * - `isLoading` é "há algo em andamento"; `isFetching`/`isMutating` separam leitura de escrita.
 *   Usam contadores, então operações independentes não derrubam o loading umas das outras.
 */
export function useTransaction() {
  const [mutating, setMutating] = useState(0);
  const [error, setError] = useState<string | null>(null);
  const { query: latest, isFetching } = useLatestQuery<QueryKey>();

  const query = useCallback(
    <T>(key: QueryKey, run: (signal: AbortSignal) => Promise<T>) =>
      latest(key, run, {
        onStart: () => setError(null),
        onError: (err) => setError(getErrorMessage(err)),
      }),
    [latest],
  );

  const mutate = useCallback(async <T>(run: () => Promise<T>): Promise<T> => {
    setMutating((n) => n + 1);
    setError(null);
    try {
      return await run();
    } catch (err) {
      setError(getErrorMessage(err));
      throw err;
    } finally {
      setMutating((n) => n - 1);
    }
  }, []);

  const getAllTransactions = useCallback(
    (
      search?: string,
      type?: string,
      category?: string,
      page: number = 0,
      size: number = 20,
    ): Promise<Page<TransactionResponse> | undefined> =>
      query("list", (signal) =>
        transactionService.getAllTransactions(
          search,
          type,
          category,
          page,
          size,
          signal,
        ),
      ),
    [query],
  );

  const getTotalRevenue = useCallback(
    (startDate?: string, endDate?: string): Promise<number | undefined> =>
      query("revenue", (signal) =>
        transactionService.getTotalRevenueForCurrentMonth(
          startDate,
          endDate,
          signal,
        ),
      ),
    [query],
  );

  const getTotalExpenses = useCallback(
    (startDate?: string, endDate?: string): Promise<number | undefined> =>
      query("expenses", (signal) =>
        transactionService.getTotalExpensesForCurrentMonth(
          startDate,
          endDate,
          signal,
        ),
      ),
    [query],
  );

  const getTotalBalance = useCallback(
    (startDate?: string, endDate?: string): Promise<number | undefined> =>
      query("balance", (signal) =>
        transactionService.getTotalBalanceForCurrentMonth(
          startDate,
          endDate,
          signal,
        ),
      ),
    [query],
  );

  const getAllCategories = useCallback(
    (): Promise<string[]> =>
      query("categories", (signal) =>
        transactionService.getAllCategories(signal),
      ),
    [query],
  );

  const updateTransaction = useCallback(
    (
      id: number,
      transaction: TransactionRequest,
    ): Promise<TransactionResponse | undefined> =>
      mutate(() => transactionService.updateTransaction(id, transaction)),
    [mutate],
  );

  const deleteTransaction = useCallback(
    (id: number): Promise<void> =>
      mutate(() => transactionService.deleteTransaction(id)),
    [mutate],
  );

  const exportTransactionsAsExcel = useCallback(
    (startDate?: string, endDate?: string): Promise<Blob | undefined> =>
      mutate(async () => {
        const data = await transactionService.exportTransactionsAsExcel(
          startDate,
          endDate,
        );
        const fileName =
          startDate && endDate
            ? `HORTIFRUTI_SANTA_LUZIA_${startDate}_a_${endDate}.xlsx`
            : (() => {
                const { month, year } = getPreviousMonth();
                return `HORTIFRUTI_SANTA_LUZIA_${month}_${year}.xlsx`;
              })();
        downloadBlob(data, fileName, { mimeType: MIME_TYPES.xlsx });
        return data;
      }),
    [mutate],
  );

  const exportTransactionsComplete = useCallback(
    (startDate?: string, endDate?: string): Promise<Blob | undefined> =>
      mutate(async () => {
        const data = await transactionService.exportTransactionsComplete(
          startDate,
          endDate,
        );
        const fileName =
          startDate && endDate
            ? `Relatorio-Hortifruti-Santa-Luzia-${startDate}_a_${endDate}.zip`
            : (() => {
                const { month, year } = getPreviousMonth();
                return `Relatorio-Hortifruti-Santa-Luzia-${month}-${year}.zip`;
              })();
        downloadBlob(data, fileName, { mimeType: MIME_TYPES.zip });
        return data;
      }),
    [mutate],
  );

  const isMutating = mutating > 0;

  return useMemo(
    () => ({
      isLoading: isFetching || isMutating,
      isFetching,
      isMutating,
      error,
      getTotalRevenue,
      getTotalExpenses,
      getTotalBalance,
      getAllTransactions,
      updateTransaction,
      deleteTransaction,
      exportTransactionsAsExcel,
      exportTransactionsComplete,
      getAllCategories,
    }),
    [
      isFetching,
      isMutating,
      error,
      getTotalRevenue,
      getTotalExpenses,
      getTotalBalance,
      getAllTransactions,
      updateTransaction,
      deleteTransaction,
      exportTransactionsAsExcel,
      exportTransactionsComplete,
      getAllCategories,
    ],
  );
}
