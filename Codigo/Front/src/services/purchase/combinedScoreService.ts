import { API_BASE_URL } from "@/config/api";
import { apiFetch } from "@/services/http/apiClient";
import { HTTP_TIMEOUT_MS } from "@/services/http/transport";
import type { Page } from "@/types/common/PagesType";
import type {
  ChangeGroupingClientResult,
  ClientLastGroupingType,
  CombinedScoreRequest,
  CombinedScoreType,
  GroupedProductType,
  PurchaseImageType,
  RecalculateGroupingResult,
} from "@/types/purchase/combinedScoreType";
import { readApiError } from "@/utils/common/httpError";
import { getAuthHeaders } from "@/utils/common/httpUtils";

export const combinedScoreService = {
  async fetchCombinedScores(
    clientId?: number,
    page = 0,
    size = 20,
  ): Promise<Page<CombinedScoreType>> {
    let url = `${API_BASE_URL}/combined-scores?page=${page}&size=${size}`;
    if (clientId) url += `&clientId=${clientId}`;

    const response = await apiFetch(url, {
      headers: getAuthHeaders(),
    });
    if (!response.ok)
      throw await readApiError(response, "Erro ao buscar agrupamentos");
    const data = await response.json();

    // O backend serializa Page via PagedModel (VIA_DTO), aninhando os metadados em "page"
    return {
      content: data.content || [],
      totalElements: data.totalElements ?? data.page?.totalElements ?? 0,
      totalPages: data.totalPages ?? data.page?.totalPages ?? 0,
      number: data.number ?? data.page?.number ?? 0,
      size: data.size ?? data.page?.size ?? 0,
      first: data.first ?? (data.page?.number ?? 0) === 0,
      last:
        data.last ??
        (data.page?.number ?? 0) >= (data.page?.totalPages ?? 1) - 1,
    };
  },

  async createCombinedScore(request: CombinedScoreRequest): Promise<string> {
    // Converte as datas para LocalDateTime (adiciona horário)
    const requestWithDateTime = {
      clientId: request.clientId,
      startDate: `${request.startDate}T00:00:00`,
      endDate: `${request.endDate}T23:59:59`,
      ...(request.confirmedAt && { confirmedAt: request.confirmedAt }),
    };

    const response = await apiFetch(`${API_BASE_URL}/combined-scores/create`, {
      method: "POST",
      headers: getAuthHeaders(),
      body: JSON.stringify(requestWithDateTime),
    });
    if (!response.ok) {
      throw await readApiError(response, "Erro ao criar agrupamento");
    }
    const data = await response.json();
    return data.message;
  },

  async cancelGrouping(id: number): Promise<string> {
    const response = await apiFetch(`${API_BASE_URL}/combined-scores/${id}`, {
      method: "DELETE",
      headers: getAuthHeaders(),
    });
    if (!response.ok)
      throw await readApiError(response, "Erro ao deletar agrupamento");
    const data = await response.json();
    return data.message;
  },

  async changeGroupingClient(
    id: number,
    newClientId: number,
  ): Promise<ChangeGroupingClientResult> {
    const response = await apiFetch(
      `${API_BASE_URL}/combined-scores/${id}/client`,
      {
        method: "PATCH",
        headers: getAuthHeaders(),
        body: JSON.stringify({ newClientId }),
      },
    );
    if (!response.ok) {
      throw await readApiError(
        response,
        "Erro ao alterar o cliente do agrupamento",
      );
    }
    return await response.json();
  },

  async recalculateGrouping(id: number): Promise<RecalculateGroupingResult> {
    const response = await apiFetch(
      `${API_BASE_URL}/combined-scores/${id}/recalculate`,
      {
        method: "POST",
        headers: getAuthHeaders(),
      },
    );
    if (!response.ok) {
      throw await readApiError(response, "Erro ao recalcular o agrupamento");
    }
    return await response.json();
  },

  async confirmPayment(id: number): Promise<string> {
    const response = await apiFetch(
      `${API_BASE_URL}/combined-scores/confirm-payment/${id}`,
      {
        method: "PATCH",
        headers: getAuthHeaders(),
      },
    );
    if (!response.ok)
      throw await readApiError(response, "Erro ao confirmar pagamento");
    const data = await response.json();
    return data.message;
  },

  async cancelPayment(id: number): Promise<string> {
    const response = await apiFetch(
      `${API_BASE_URL}/combined-scores/cancel-payment/${id}`,
      {
        method: "PATCH",
        headers: getAuthHeaders(),
      },
    );
    if (!response.ok)
      throw await readApiError(response, "Erro ao cancelar pagamento");
    const data = await response.json();
    return data.message;
  },

  async fetchGroupedProducts(
    combinedScoreId: number,
  ): Promise<GroupedProductType[]> {
    const response = await apiFetch(
      `${API_BASE_URL}/combined-scores/${combinedScoreId}/grouped-products`,
      { headers: getAuthHeaders() },
    );
    if (!response.ok)
      throw await readApiError(response, "Erro ao buscar produtos agrupados");
    return await response.json();
  },

  async fetchImages(combinedScoreId: number): Promise<PurchaseImageType[]> {
    const response = await apiFetch(
      `${API_BASE_URL}/combined-scores/${combinedScoreId}/imagens`,
      { headers: getAuthHeaders() },
    );
    if (!response.ok)
      throw await readApiError(response, "Erro ao buscar fotos do agrupamento");
    return await response.json();
  },

  async downloadPhotosPdf(combinedScoreId: number): Promise<Blob> {
    const response = await apiFetch(
      `${API_BASE_URL}/combined-scores/${combinedScoreId}/fotos/pdf`,
      { timeoutMs: HTTP_TIMEOUT_MS.transfer, headers: getAuthHeaders() },
    );
    if (!response.ok)
      throw await readApiError(
        response,
        "Erro ao baixar PDF de fotos do agrupamento",
      );
    return await response.blob();
  },

  async fetchLastGroupingPerClient(): Promise<ClientLastGroupingType[]> {
    const response = await apiFetch(
      `${API_BASE_URL}/combined-scores/last-per-client`,
      {
        headers: getAuthHeaders(),
      },
    );
    if (!response.ok)
      throw await readApiError(response, "Erro ao buscar últimos agrupamentos");
    return await response.json();
  },

  async createWildcardBillet(clientId: number, value: number): Promise<number> {
    const response = await apiFetch(
      `${API_BASE_URL}/combined-scores/create-wildcard-billet`,
      {
        method: "POST",
        headers: getAuthHeaders(),
        body: JSON.stringify({ clientId, value }),
      },
    );
    if (!response.ok)
      throw await readApiError(response, "Erro ao criar boleto avulso");
    return await response.json();
  },
};
