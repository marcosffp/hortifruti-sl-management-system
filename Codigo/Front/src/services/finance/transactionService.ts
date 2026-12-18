import { API_BASE_URL } from "@/config/api";
import { apiFetch } from "@/services/http/apiClient";
import { HTTP_TIMEOUT_MS } from "@/services/http/transport";
import type { Page } from "@/types/common/PagesType";
import { getCurrentMonthInterval } from "@/utils/common/dateUtils";
import { readApiError } from "@/utils/common/httpError";
import { getAuthHeaders } from "@/utils/common/httpUtils";
import { logError } from "@/utils/common/logger";

export interface TransactionResponse {
  id: number;
  document: string | null;
  history: string;
  category: string;
  transactionType: "CREDITO" | "DEBITO";
  transactionDate: string;
  amount: number;
  bank: string;
  /** Origem do lançamento (StatementOrigin). */
  origin?: string;
  /**
   * Metadados bancários da importação (TransactionResponse). Podem ser `null` (registros antigos) ou
   * `""` (o Sicoob grava vazio). NÃO têm valor padrão: o modal os devolve exatamente como vieram.
   */
  codHistory: string | null;
  batch: string | null;
  sourceAgency: string | null;
}

/**
 * Corpo de `PUT /transactions/{id}` (TransactionRequest do backend). Todos os campos são
 * obrigatórios lá (@NotNull/@NotBlank), inclusive `document`. `bank` NÃO faz parte do contrato:
 * o backend ignora o campo, então ele não é enviado.
 */
export interface TransactionRequest {
  /** Opcional: texto vazio limpa o documento no backend. */
  document: string;
  history: string;
  category: string;
  transactionType: "CREDITO" | "DEBITO";
  transactionDate: string;
  amount: number;
  /** `null` = "não alterar" (nunca apaga o valor existente). */
  codHistory: string | null;
  batch: string | null;
  sourceAgency: string | null;
}

export const transactionService = {
  getDateRange(startDate?: string, endDate?: string) {
    if (startDate && endDate) {
      return { startDate, endDate };
    }

    const { start, end } = getCurrentMonthInterval(); // YYYY-MM-DD, mês de Brasília
    return { startDate: start, endDate: end };
  },

  async getTotalRevenueForCurrentMonth(
    startDate?: string,
    endDate?: string,
    signal?: AbortSignal,
  ): Promise<number> {
    try {
      const { startDate: defaultStartDate, endDate: defaultEndDate } =
        this.getDateRange(startDate, endDate);
      const params = new URLSearchParams({
        startDate: defaultStartDate,
        endDate: defaultEndDate,
      });
      const response = await apiFetch(
        `${API_BASE_URL}/transactions/revenue?${params.toString()}`,
        {
          method: "GET",
          signal,
          headers: getAuthHeaders(),
        },
      );
      if (!response.ok) {
        throw await readApiError(response, "Erro ao buscar receita total");
      }
      const data = await response.json();
      return data;
    } catch (error) {
      logError("Erro ao buscar receita total:", error);
      throw error;
    }
  },

  async getTotalExpensesForCurrentMonth(
    startDate?: string,
    endDate?: string,
    signal?: AbortSignal,
  ): Promise<number> {
    try {
      const { startDate: defaultStartDate, endDate: defaultEndDate } =
        this.getDateRange(startDate, endDate);
      const params = new URLSearchParams({
        startDate: defaultStartDate,
        endDate: defaultEndDate,
      });
      const response = await apiFetch(
        `${API_BASE_URL}/transactions/expenses?${params.toString()}`,
        {
          method: "GET",
          signal,
          headers: getAuthHeaders(),
        },
      );
      if (!response.ok) {
        throw await readApiError(response, "Erro ao buscar despesas totais");
      }
      const data = await response.json();
      return data;
    } catch (error) {
      logError("Erro ao buscar despesas totais:", error);
      throw error;
    }
  },

  async getTotalBalanceForCurrentMonth(
    startDate?: string,
    endDate?: string,
    signal?: AbortSignal,
  ): Promise<number> {
    try {
      const { startDate: defaultStartDate, endDate: defaultEndDate } =
        this.getDateRange(startDate, endDate);
      const params = new URLSearchParams({
        startDate: defaultStartDate,
        endDate: defaultEndDate,
      });
      const response = await apiFetch(
        `${API_BASE_URL}/transactions/balance?${params.toString()}`,
        {
          method: "GET",
          signal,
          headers: getAuthHeaders(),
        },
      );
      if (!response.ok) {
        throw await readApiError(response, "Erro ao buscar saldo total");
      }
      const data = await response.json();
      return data;
    } catch (error) {
      logError("Erro ao buscar saldo total:", error);
      throw error;
    }
  },

  async getAllTransactions(
    search?: string,
    type?: string,
    category?: string,
    page = 0,
    size = 20,
    signal?: AbortSignal,
  ): Promise<Page<TransactionResponse>> {
    const params = new URLSearchParams();
    if (search) params.append("search", search);
    if (type && type !== "Todos os tipos")
      params.append("type", type === "Entrada" ? "CREDITO" : "DEBITO");
    if (category && category !== "Todas as categorias")
      params.append("category", category);
    params.append("page", page.toString());
    params.append("size", size.toString());

    const queryString = params.toString();
    const url = `${API_BASE_URL}/transactions${queryString ? `?${queryString}` : ""}`;

    const response = await apiFetch(url, {
      method: "GET",
      signal,
      headers: getAuthHeaders(),
    });

    if (!response.ok) {
      throw await readApiError(response, "Erro ao buscar todas as transações");
    }

    const data = await response.json();

    const totalPages = data.totalPages || data.page?.totalPages || 0;
    const number = data.number || data.page?.number || 0;

    const result: Page<TransactionResponse> = {
      content: data.content || [],
      totalPages,
      totalElements: data.totalElements || data.page?.totalElements || 0,
      size: data.size || data.page?.size || 0,
      number,
      first: number === 0,
      last: totalPages === 0 || number >= totalPages - 1,
    };

    return result;
  },

  async updateTransaction(
    id: number,
    transaction: TransactionRequest,
  ): Promise<TransactionResponse> {
    try {
      const response = await apiFetch(`${API_BASE_URL}/transactions/${id}`, {
        method: "PUT",
        headers: { "Content-Type": "application/json", ...getAuthHeaders() },
        body: JSON.stringify(transaction),
      });

      if (!response.ok) {
        throw await readApiError(response, "Erro ao atualizar transação");
      }

      const data = await response.json();
      return data;
    } catch (error) {
      logError("Erro ao atualizar transação:", error);
      throw error;
    }
  },

  async deleteTransaction(id: number): Promise<void> {
    try {
      const response = await apiFetch(`${API_BASE_URL}/transactions/${id}`, {
        method: "DELETE",
        headers: getAuthHeaders(),
      });
      if (!response.ok) {
        throw await readApiError(response, "Erro ao deletar transação");
      }
    } catch (error) {
      logError("Erro ao deletar transação:", error);
      throw error;
    }
  },

  async exportTransactionsAsExcel(
    startDate?: string,
    endDate?: string,
  ): Promise<Blob> {
    try {
      const params = new URLSearchParams();
      if (startDate) params.append("startDate", startDate);
      if (endDate) params.append("endDate", endDate);
      const query = params.toString();

      const response = await apiFetch(
        `${API_BASE_URL}/transactions/export${query ? `?${query}` : ""}`,
        {
          timeoutMs: HTTP_TIMEOUT_MS.transfer,
          method: "POST",
          headers: getAuthHeaders(),
        },
      );
      if (!response.ok) {
        throw await readApiError(response, "Erro ao exportar transações");
      }
      const blob = await response.blob();
      return blob;
    } catch (error) {
      logError("Erro ao exportar transações:", error);
      throw error;
    }
  },

  async exportTransactionsComplete(
    startDate?: string,
    endDate?: string,
  ): Promise<Blob> {
    try {
      const params = new URLSearchParams();
      if (startDate) params.append("startDate", startDate);
      if (endDate) params.append("endDate", endDate);
      const queryString = params.toString();

      const response = await apiFetch(
        `${API_BASE_URL}/transactions/export-complete${queryString ? `?${queryString}` : ""}`,
        {
          timeoutMs: HTTP_TIMEOUT_MS.transfer,
          method: "POST",
          headers: getAuthHeaders(),
        },
      );
      if (!response.ok) {
        throw await readApiError(
          response,
          "Erro ao exportar relatório completo",
        );
      }
      const blob = await response.blob();
      return blob;
    } catch (error) {
      logError("Erro ao exportar relatório completo:", error);
      throw error;
    }
  },

  async getAllCategories(signal?: AbortSignal): Promise<string[]> {
    const response = await apiFetch(`${API_BASE_URL}/transactions/categories`, {
      headers: getAuthHeaders(),
      signal,
    });
    if (!response.ok)
      throw await readApiError(response, "Erro ao buscar categorias");
    return await response.json();
  },
};
