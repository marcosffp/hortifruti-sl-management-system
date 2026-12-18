import { API_BASE_URL } from "@/config/api";
import { apiFetch } from "@/services/http/apiClient";
import { InvalidResponseError, readApiError } from "@/utils/common/httpError";
import { getAuthHeaders } from "@/utils/common/httpUtils";

export interface BankBalance {
  saldoDisponivel: number;
  detalhado: boolean;
  consultadoEm: string;
}

function isBankBalance(value: unknown): value is BankBalance {
  if (typeof value !== "object" || value === null) return false;
  const v = value as Record<string, unknown>;
  return (
    typeof v.saldoDisponivel === "number" &&
    Number.isFinite(v.saldoDisponivel) &&
    typeof v.consultadoEm === "string"
  );
}

export const bankBalanceService = {
  async getSaldoDisponivel(signal?: AbortSignal): Promise<BankBalance> {
    const response = await apiFetch(`${API_BASE_URL}/finance/bank-balance`, {
      method: "GET",
      headers: getAuthHeaders(),
      // Prioridade baixa: não pode disputar conexão com a navegação do usuário para outras telas.
      priority: "low",
      signal,
    });

    if (!response.ok) {
      throw await readApiError(response, "Erro ao buscar saldo bancário");
    }

    const body: unknown = await response.json().catch(() => null);
    if (!isBankBalance(body)) {
      // Resposta 2xx fora do contrato: vira erro tratável no card, nunca uma exceção de renderização.
      throw new InvalidResponseError("Resposta inválida do servidor.");
    }
    return body;
  },
};
