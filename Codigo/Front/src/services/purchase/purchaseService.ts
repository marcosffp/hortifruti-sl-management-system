import { API_BASE_URL } from "@/config/api";
import { apiFetch } from "@/services/http/apiClient";
import { HTTP_TIMEOUT_MS } from "@/services/http/transport";
import type { Page } from "@/types/common/PagesType";
import type {
  ChangePurchaseClientResult,
  DuplicatePurchaseResult,
  InvoiceProductType,
  InvoiceProductUpdate,
  ManualPurchaseItemRequest,
  ManualPurchaseRequest,
  PurchaseType,
} from "@/types/purchase/purchaseType";
import { readApiError } from "@/utils/common/httpError";
import {
  getAuthHeaders,
  getAuthHeadersForFormData,
} from "@/utils/common/httpUtils";

export const purchaseService = {
  async uploadPurchases(files: File[]): Promise<{ message: string }> {
    const formData = new FormData();
    formData.append("file", files[files.length - 1]);

    const response = await apiFetch(`${API_BASE_URL}/purchases/process`, {
      method: "POST",
      headers: getAuthHeadersForFormData(),
      body: formData,
    });

    if (!response.ok) {
      throw await readApiError(response, "Erro ao enviar arquivos");
    }

    const data = await response.json();
    return { message: data.message };
  },

  async createManualPurchase(
    payload: ManualPurchaseRequest,
  ): Promise<PurchaseType> {
    const headers = {
      ...(getAuthHeaders() || {}),
      "Content-Type": "application/json",
    };
    const response = await apiFetch(`${API_BASE_URL}/purchases/manual`, {
      method: "POST",
      headers,
      body: JSON.stringify(payload),
    });

    if (!response.ok) {
      throw await readApiError(response, "Erro ao criar compra");
    }

    return await response.json();
  },

  async fetchPurchaseFiles(
    clientId: number,
    page = 0,
    size = 10,
  ): Promise<Page<PurchaseType>> {
    const response = await apiFetch(
      `${API_BASE_URL}/purchases/client/${clientId}/ordered?page=${page}&size=${size}`,
      {
        headers: getAuthHeaders(),
      },
    );
    if (!response.ok)
      throw await readApiError(response, "Erro ao buscar arquivos de compra");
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

  async deletePurchaseFile(fileId: number): Promise<{ message: string }> {
    const response = await apiFetch(`${API_BASE_URL}/purchases/${fileId}`, {
      method: "DELETE",
      headers: getAuthHeaders(),
    });

    if (!response.ok) {
      throw await readApiError(response, "Erro ao deletar arquivo");
    }

    const data = await response.json();
    return { message: data.message };
  },

  async fetchInvoiceProducts(
    purchaseId: number,
  ): Promise<InvoiceProductType[]> {
    const response = await apiFetch(
      `${API_BASE_URL}/purchases/${purchaseId}/products`,
      { headers: getAuthHeaders() },
    );
    if (!response.ok)
      throw await readApiError(response, "Erro ao buscar produtos da compra");
    return await response.json();
  },

  async addInvoiceProduct(
    purchaseId: number,
    item: ManualPurchaseItemRequest,
  ): Promise<InvoiceProductType> {
    const headers = {
      ...(getAuthHeaders() || {}),
      "Content-Type": "application/json",
    };
    const response = await apiFetch(
      `${API_BASE_URL}/purchases/${purchaseId}/products`,
      {
        method: "POST",
        headers,
        body: JSON.stringify(item),
      },
    );

    if (!response.ok) {
      throw await readApiError(response, "Erro ao adicionar produto (status)");
    }

    return await response.json();
  },

  async duplicatePurchase(
    purchaseId: number,
  ): Promise<DuplicatePurchaseResult> {
    const response = await apiFetch(
      `${API_BASE_URL}/purchases/${purchaseId}/duplicate`,
      {
        method: "POST",
        headers: getAuthHeaders(),
      },
    );
    if (!response.ok) {
      throw await readApiError(response, "Erro ao duplicar a compra (status)");
    }
    return await response.json();
  },

  async updatePurchaseDate(
    purchaseId: number,
    purchaseDate: string,
  ): Promise<PurchaseType> {
    const headers = {
      ...(getAuthHeaders() || {}),
      "Content-Type": "application/json",
    };
    const response = await apiFetch(
      `${API_BASE_URL}/purchases/${purchaseId}/date`,
      {
        method: "PATCH",
        headers,
        body: JSON.stringify({ purchaseDate }),
      },
    );
    if (!response.ok) {
      throw await readApiError(response, "Erro ao atualizar a data (status)");
    }
    return await response.json();
  },

  async changePurchaseClient(
    purchaseId: number,
    newClientId: number,
  ): Promise<ChangePurchaseClientResult> {
    const headers = {
      ...(getAuthHeaders() || {}),
      "Content-Type": "application/json",
    };
    const response = await apiFetch(
      `${API_BASE_URL}/purchases/${purchaseId}/client`,
      {
        method: "PATCH",
        headers,
        body: JSON.stringify({ newClientId }),
      },
    );
    if (!response.ok) {
      throw await readApiError(
        response,
        "Erro ao alterar o cliente da compra (status)",
      );
    }
    return await response.json();
  },

  async updateInvoiceProduct(
    id: number,
    update: InvoiceProductUpdate,
  ): Promise<InvoiceProductType> {
    const headers = {
      ...(getAuthHeaders() || {}),
      "Content-Type": "application/json",
    };
    const response = await apiFetch(`${API_BASE_URL}/invoice-products/${id}`, {
      method: "PUT",
      headers,
      body: JSON.stringify(update),
    });

    if (!response.ok) {
      throw await readApiError(response, "Erro ao atualizar produto (status)");
    }

    return await response.json();
  },

  async deleteInvoiceProduct(productId: number): Promise<void> {
    const response = await apiFetch(
      `${API_BASE_URL}/invoice-products/${productId}`,
      {
        method: "DELETE",
        headers: getAuthHeaders(),
      },
    );
    if (!response.ok)
      throw await readApiError(response, "Erro ao deletar produto");
  },

  async fetchPurchaseImage(purchaseId: number): Promise<Blob> {
    const response = await apiFetch(
      `${API_BASE_URL}/purchases/${purchaseId}/imagem`,
      { timeoutMs: HTTP_TIMEOUT_MS.transfer, headers: getAuthHeaders() },
    );
    if (!response.ok)
      throw await readApiError(response, "Falha ao carregar a foto");
    return await response.blob();
  },
};
