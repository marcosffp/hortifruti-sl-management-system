import { API_BASE_URL } from "@/config/api";
import { apiFetch } from "@/services/http/apiClient";
import type { FiscalProductType } from "@/types/purchase/purchaseType";
import { readApiError } from "@/utils/common/httpError";
import { getAuthHeaders } from "@/utils/common/httpUtils";

export const fiscalProductService = {
  async getFiscalProducts(): Promise<FiscalProductType[]> {
    const response = await apiFetch(`${API_BASE_URL}/fiscal-products`, {
      headers: getAuthHeaders(),
    });

    if (!response.ok)
      throw await readApiError(response, "Erro ao buscar catálogo de produtos");
    return await response.json();
  },
};
