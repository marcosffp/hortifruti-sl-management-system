import { API_BASE_URL } from "@/config/api";
import { apiFetch } from "@/services/http/apiClient";
import { HTTP_TIMEOUT_MS } from "@/services/http/transport";
import type {
  BilletFilters,
  BilletResponse,
  OpenBilletResponse,
} from "@/types/billet/billetType";
import { readApiError } from "@/utils/common/httpError";
import { getAuthHeaders } from "@/utils/common/httpUtils";
import { logError } from "@/utils/common/logger";

/**
 * TRANSIÇÃO GET → POST (remover depois de frontend E backend estarem publicados e estáveis).
 *
 * Backend (Railway) e frontend (Vercel) são publicados separadamente, então há uma janela em que o
 * frontend novo fala com o backend antigo, que só conhece `GET /billet/generate/{id}`. Nesse caso o
 * `POST` recebe **405**, que o Spring devolve ANTES de executar qualquer código da rota: é prova de
 * que nada foi emitido. Só nesse caso, e uma única vez, repete-se como `GET` (o comportamento que o
 * backend antigo já tinha). Nenhum outro status ou falha de rede dispara o `GET`: uma falha de rede
 * ou 5xx é ambígua (o boleto pode ter sido emitido) e NUNCA é repetida.
 *
 * Com o backend novo não existe `GET` (405), então este desvio nunca emite nada por GET. A ordem de
 * publicação recomendada é frontend primeiro, backend depois (ver DIAGNOSTICO_TECNICO_FRONTEND.md,
 * seção 21.6). Para remover: apague esta constante e o `if` marcado em `generateBillet`.
 */
const LEGACY_GET_FALLBACK_ON_405 = true;

export const billetService = {
  /**
   * Emite o boleto do agrupamento: `POST /billet/generate/{id}?number=&dueDate=`. Não é idempotente
   * no provedor; o backend recusa a segunda emissão (400) e bloqueia reemissão enquanto houver
   * desfecho incerto. Por isso NUNCA deve ser repetido automaticamente (o cliente HTTP só repete GET).
   */
  async generateBillet(
    combinedScoreId: number,
    number: string,
    dueDate?: string,
  ): Promise<Blob> {
    try {
      let url = `${API_BASE_URL}/billet/generate/${combinedScoreId}?number=${encodeURIComponent(number)}`;

      if (dueDate) {
        url += `&dueDate=${encodeURIComponent(dueDate)}`;
      }

      // POST: a operação EMITE um boleto no provedor (efeito colateral real). Um GET poderia ser
      // repetido por cache/prefetch/proxy. O backend não serve mais GET nesta rota (405).
      const init = {
        headers: getAuthHeaders(),
      };
      let response = await apiFetch(url, {
        timeoutMs: HTTP_TIMEOUT_MS.transfer,
        ...init,
        method: "POST",
      });

      // Backend antigo (só GET): 405 prova que o POST não foi executado. Ver LEGACY_GET_FALLBACK_ON_405.
      if (LEGACY_GET_FALLBACK_ON_405 && response.status === 405) {
        response = await apiFetch(url, {
          timeoutMs: HTTP_TIMEOUT_MS.transfer,
          ...init,
          method: "GET",
        });
      }

      if (!response.ok) {
        throw await readApiError(response, "Erro ao gerar boleto");
      }

      const result = await response.blob();
      return result;
    } catch (error) {
      logError("Falha ao gerar boleto:", error);
      throw error;
    }
  },

  async fetchBilletInfo(combinedScoreId: number): Promise<BilletResponse> {
    try {
      const response = await apiFetch(
        `${API_BASE_URL}/billet/${combinedScoreId}`,
        {
          method: "GET",
          headers: getAuthHeaders(),
        },
      );

      if (!response.ok) {
        throw await readApiError(
          response,
          "Erro ao buscar informações do boleto",
        );
      }

      const result: BilletResponse = await response.json();
      return result;
    } catch (error) {
      logError("Falha ao buscar informações do boleto:", error);
      throw error;
    }
  },

  async getClientBillets(
    clientId: number,
    filters?: BilletFilters,
  ): Promise<BilletResponse[]> {
    try {
      const params = new URLSearchParams();
      if (filters?.codigoSituacao)
        params.append("codigoSituacao", String(filters.codigoSituacao));
      if (filters?.dataInicio) params.append("dataInicio", filters.dataInicio);
      if (filters?.dataFim) params.append("dataFim", filters.dataFim);
      const queryString = params.toString();

      const response = await apiFetch(
        `${API_BASE_URL}/billet/client/${clientId}${queryString ? `?${queryString}` : ""}`,
        {
          method: "GET",
          headers: getAuthHeaders(),
        },
      );

      if (!response.ok) {
        throw await readApiError(response, "Erro ao buscar boletos do cliente");
      }

      const result: BilletResponse[] = await response.json();
      return result;
    } catch (error) {
      logError("Falha ao buscar boletos do cliente:", error);
      throw error;
    }
  },

  async getOpenBillets(): Promise<OpenBilletResponse[]> {
    try {
      const response = await apiFetch(`${API_BASE_URL}/billet/open`, {
        method: "GET",
        headers: getAuthHeaders(),
      });

      if (!response.ok) {
        throw await readApiError(response, "Erro ao buscar boletos em aberto");
      }

      const result: OpenBilletResponse[] = await response.json();
      return result;
    } catch (error) {
      logError("Falha ao buscar boletos em aberto:", error);
      throw error;
    }
  },

  async issueCopy(combinedScoreId: number): Promise<Blob> {
    try {
      const response = await apiFetch(
        `${API_BASE_URL}/billet/issue-copy/${combinedScoreId}`,
        {
          timeoutMs: HTTP_TIMEOUT_MS.transfer,
          method: "GET",
          headers: getAuthHeaders(),
        },
      );

      if (!response.ok) {
        throw await readApiError(response, "Erro ao emitir 2ª via do boleto");
      }

      const result = await response.blob();
      return result;
    } catch (error) {
      logError("Falha ao emitir 2ª via do boleto:", error);
      throw error;
    }
  },

  async downloadStoredBillet(combinedScoreId: number): Promise<Blob> {
    try {
      const response = await apiFetch(
        `${API_BASE_URL}/billet/${combinedScoreId}/file`,
        {
          timeoutMs: HTTP_TIMEOUT_MS.transfer,
          method: "GET",
          headers: getAuthHeaders(),
        },
      );

      if (!response.ok) {
        throw await readApiError(response, "Erro ao baixar boleto armazenado");
      }

      const result = await response.blob();
      return result;
    } catch (error) {
      logError("Falha ao baixar boleto armazenado:", error);
      throw error;
    }
  },

  async cancelBillet(combinedScoreId: number): Promise<string> {
    try {
      const response = await apiFetch(
        `${API_BASE_URL}/billet/cancel/${combinedScoreId}`,
        {
          timeoutMs: HTTP_TIMEOUT_MS.transfer,
          method: "POST",
          headers: getAuthHeaders(),
        },
      );

      if (!response.ok) {
        throw await readApiError(response, "Erro ao cancelar boleto");
      }

      const result = await response.text();
      return result;
    } catch (error) {
      logError("Falha ao cancelar boleto:", error);
      throw error;
    }
  },

  async cancelBilletByNumber(nossoNumero: string): Promise<string> {
    try {
      const response = await apiFetch(
        `${API_BASE_URL}/billet/cancel-by-number?nossoNumero=${encodeURIComponent(nossoNumero)}`,
        {
          timeoutMs: HTTP_TIMEOUT_MS.transfer,
          method: "POST",
          headers: getAuthHeaders(),
        },
      );

      if (!response.ok) {
        throw await readApiError(response, "Erro ao cancelar boleto", {
          plainText: true,
        });
      }

      return await response.text();
    } catch (error) {
      logError("Falha ao cancelar boleto avulso:", error);
      throw error;
    }
  },

  async markBilletAsPaid(combinedScoreId: number): Promise<string> {
    try {
      const response = await apiFetch(
        `${API_BASE_URL}/billet/mark-paid/${combinedScoreId}`,
        {
          method: "PATCH",
          headers: getAuthHeaders(),
        },
      );

      if (!response.ok) {
        throw await readApiError(response, "Erro ao confirmar pagamento", {
          plainText: true,
        });
      }

      return await response.text();
    } catch (error) {
      logError("Falha ao confirmar pagamento do boleto:", error);
      throw error;
    }
  },
};
