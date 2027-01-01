import { API_BASE_URL } from "@/config/api";
import { apiFetch } from "@/services/http/apiClient";
import { InvalidResponseError, readApiError } from "@/utils/common/httpError";
import { getAuthHeaders } from "@/utils/common/httpUtils";
import { logError } from "@/utils/common/logger";

export interface TopProduct {
  Nome: string;
  QuantidadeTotal: number;
  ValorTotal: number;
}

export interface TopProductByQuantity {
  Nome: string;
  QuantidadeTotal: number;
}

export interface DashboardData {
  Totais: {
    TotalReceita: number;
    TotalCusto: number;
    MargemLucro: number;
  };
  ReceitasPorTipo: {
    VendasCartao: number;
    VendasPix: number;
  };
  FluxoDeCaixa: {
    [month: string]: {
      Receitas?: number;
      Despesas?: number;
    };
  };
  PorcentagemPorCategoria: {
    [category: string]: {
      Porcentagem: number;
      Valor: number;
    };
  };
  RankingCategoriasGastos: Array<{
    Categoria: string;
    Rank: number;
    Valor: number;
  }>;
  "Fluxo de Vendas": {
    [week: string]: number;
  };
  "Produtos em Alta": TopProduct[];
  Top10ProdutosPorQuantidade: TopProductByQuantity[];
}

export interface GetDashboardDataParams {
  startDate: string;
  endDate: string;
  month: number;
  year: number;
  signal?: AbortSignal;
}

export const dashboardService = {
  async getDashboardData({
    startDate,
    endDate,
    month,
    year,
    signal,
  }: GetDashboardDataParams): Promise<DashboardData> {
    try {
      const params = new URLSearchParams({
        startDate,
        endDate,
        month: month.toString(),
        year: year.toString(),
      });
      const response = await apiFetch(
        `${API_BASE_URL}/dashboard?${params.toString()}`,
        {
          method: "GET",
          headers: getAuthHeaders(),
          // Prioridade baixa: essa chamada é lenta (consulta APIs fiscais externas) e não pode
          // disputar conexão com a navegação do usuário para outras telas.
          priority: "low",
          signal,
        },
      );

      if (!response.ok) {
        throw await readApiError(response, "Erro ao buscar dados do dashboard");
      }

      const data: unknown = await response.json().catch(() => null);
      if (typeof data !== "object" || data === null || Array.isArray(data)) {
        throw new InvalidResponseError("Resposta inválida do servidor.");
      }
      return data as DashboardData;
    } catch (error) {
      if (!(error instanceof DOMException && error.name === "AbortError")) {
        logError("Erro ao buscar dados do dashboard:", error);
      }
      throw error;
    }
  },
};
