import { API_BASE_URL } from "@/config/api";
import { apiFetch } from "@/services/http/apiClient";
import { HTTP_TIMEOUT_MS } from "@/services/http/transport";
import type {
  AnnulmentResponse,
  InvoiceCancelResponse,
  InvoiceResponse,
  InvoiceResponseGet,
  InvoiceWithBilletResponse,
  InvoiceWithBilletResult,
  OpenInvoiceResponse,
} from "@/types/invoice/invoiceType";
import { readApiError } from "@/utils/common/httpError";
import { getAuthHeaders } from "@/utils/common/httpUtils";
import { logError } from "@/utils/common/logger";

function base64ToBlob(
  base64: string,
  mimeType: string,
  fieldName: string,
): Blob {
  if (!base64 || typeof base64 !== "string") {
    throw new Error(
      `Resposta do servidor veio sem o campo "${fieldName}" esperado`,
    );
  }

  let byteCharacters: string;
  try {
    byteCharacters = atob(base64);
  } catch {
    throw new Error(
      `Campo "${fieldName}" da resposta do servidor não é um base64 válido`,
    );
  }

  const byteNumbers = new Array(byteCharacters.length);
  for (let i = 0; i < byteCharacters.length; i++) {
    byteNumbers[i] = byteCharacters.charCodeAt(i);
  }
  return new Blob([new Uint8Array(byteNumbers)], { type: mimeType });
}

export const invoiceService = {
  async generateInvoice(
    combinedScoreId: number,
    dadosAdicionais?: string,
  ): Promise<InvoiceResponse> {
    try {
      let url = `${API_BASE_URL}/invoices/issue/${combinedScoreId}`;

      if (dadosAdicionais?.trim()) {
        url += `?dadosAdicionais=${encodeURIComponent(dadosAdicionais)}`;
      }

      const response = await apiFetch(url, {
        timeoutMs: HTTP_TIMEOUT_MS.transfer,
        method: "POST",
        headers: getAuthHeaders(),
      });

      if (!response.ok) {
        throw await readApiError(response, "Erro ao gerar nota fiscal");
      }

      const result: InvoiceResponse = await response.json();
      return result;
    } catch (error) {
      logError("Falha ao gerar nota fiscal:", error);
      throw error;
    }
  },

  async fetchInvoiceInfo(ref: string): Promise<InvoiceResponseGet> {
    try {
      const response = await apiFetch(
        `${API_BASE_URL}/invoices/consulta/${ref}`,
        {
          method: "GET",
          headers: getAuthHeaders(),
        },
      );

      if (!response.ok) {
        throw await readApiError(
          response,
          "Erro ao buscar informações da nota fiscal",
        );
      }

      const result: InvoiceResponseGet = await response.json();
      return result;
    } catch (error) {
      logError("Falha ao buscar informações da nota fiscal:", error);
      throw error;
    }
  },

  async downloadDanfe(ref: string): Promise<Blob> {
    try {
      const response = await apiFetch(`${API_BASE_URL}/invoices/${ref}/danfe`, {
        timeoutMs: HTTP_TIMEOUT_MS.transfer,
        method: "GET",
        headers: getAuthHeaders(),
      });

      if (!response.ok) {
        throw await readApiError(response, "Erro ao baixar DANFE");
      }

      const result = await response.blob();
      return result;
    } catch (error) {
      logError("Falha ao baixar DANFE:", error);
      throw error;
    }
  },

  async downloadXml(ref: string): Promise<Blob> {
    try {
      const response = await apiFetch(
        `${API_BASE_URL}/invoices/${ref}/xml/download`,
        {
          timeoutMs: HTTP_TIMEOUT_MS.transfer,
          method: "GET",
          headers: getAuthHeaders(),
        },
      );

      if (!response.ok) {
        throw await readApiError(response, "Erro ao baixar XML");
      }

      const result = await response.blob();
      return result;
    } catch (error) {
      logError("Falha ao baixar XML:", error);
      throw error;
    }
  },

  async issueInvoiceAndBillet(
    combinedScoreId: number,
    dadosAdicionais?: string,
    dueDate?: string,
  ): Promise<InvoiceWithBilletResult> {
    try {
      const params = new URLSearchParams();
      if (dadosAdicionais?.trim()) {
        params.append("dadosAdicionais", dadosAdicionais);
      }
      if (dueDate) {
        params.append("dueDate", dueDate);
      }
      const queryString = params.toString();
      const url = `${API_BASE_URL}/invoices/issue-with-billet/${combinedScoreId}${queryString ? `?${queryString}` : ""}`;

      const response = await apiFetch(url, {
        timeoutMs: HTTP_TIMEOUT_MS.transfer,
        method: "POST",
        headers: getAuthHeaders(),
      });

      if (!response.ok) {
        throw await readApiError(
          response,
          "Erro ao gerar nota fiscal e boleto",
        );
      }

      const result: InvoiceWithBilletResponse = await response.json();
      return {
        invoiceRef: result.invoiceRef,
        invoiceNumber: result.invoiceNumber,
        billetNumber: result.billetNumber,
        danfeBlob: base64ToBlob(
          result.danfeBase64,
          "application/pdf",
          "danfeBase64",
        ),
        xmlBlob: base64ToBlob(result.xmlBase64, "application/xml", "xmlBase64"),
        billetBlob: base64ToBlob(
          result.billetBase64,
          "application/pdf",
          "billetBase64",
        ),
      };
    } catch (error) {
      logError("Falha ao gerar nota fiscal e boleto vinculado:", error);
      throw error;
    }
  },

  async getOpenInvoiceOnly(): Promise<OpenInvoiceResponse[]> {
    try {
      const response = await apiFetch(`${API_BASE_URL}/invoices/open`, {
        method: "GET",
        headers: getAuthHeaders(),
      });

      if (!response.ok) {
        throw await readApiError(
          response,
          "Erro ao buscar notas fiscais em aberto",
        );
      }

      const result: OpenInvoiceResponse[] = await response.json();
      return result;
    } catch (error) {
      logError("Falha ao buscar notas fiscais em aberto:", error);
      throw error;
    }
  },

  async reconcileInvoiceStatus(combinedScoreId: number): Promise<string> {
    try {
      const response = await apiFetch(
        `${API_BASE_URL}/invoices/${combinedScoreId}/reconciliar`,
        {
          timeoutMs: HTTP_TIMEOUT_MS.transfer,
          method: "POST",
          headers: getAuthHeaders(),
        },
      );

      if (!response.ok) {
        throw await readApiError(response, "Erro ao reconciliar nota fiscal", {
          plainText: true,
        });
      }

      return await response.text();
    } catch (error) {
      logError("Falha ao reconciliar status da nota fiscal:", error);
      throw error;
    }
  },

  async cancelInvoice(ref: string): Promise<InvoiceCancelResponse> {
    try {
      // O motivo do cancelamento não é mais enviado pelo cliente — o backend
      // sempre usa a justificativa fixa "Cancelamento extemporâneo".
      const response = await apiFetch(
        `${API_BASE_URL}/invoices/${ref}/cancel`,
        {
          timeoutMs: HTTP_TIMEOUT_MS.transfer,
          method: "DELETE",
          headers: getAuthHeaders(),
        },
      );

      if (!response.ok) {
        throw await readApiError(response, "Erro ao cancelar nota fiscal");
      }

      const result: InvoiceCancelResponse = await response.json();
      return result;
    } catch (error) {
      logError("Falha ao cancelar nota fiscal:", error);
      throw error;
    }
  },

  async annulInvoice(ref: string): Promise<AnnulmentResponse> {
    try {
      const response = await apiFetch(
        `${API_BASE_URL}/invoices/${encodeURIComponent(ref)}/annul`,
        {
          timeoutMs: HTTP_TIMEOUT_MS.transfer,
          method: "POST",
          headers: getAuthHeaders(),
        },
      );

      if (!response.ok) {
        throw await readApiError(response, "Erro ao emitir NF-e de anulação");
      }

      return await response.json();
    } catch (error) {
      logError("Falha ao emitir NF-e de anulação:", error);
      throw error;
    }
  },

  async getAnnulment(annulmentRef: string): Promise<AnnulmentResponse> {
    const response = await apiFetch(
      `${API_BASE_URL}/invoices/annulments/${encodeURIComponent(annulmentRef)}`,
      { method: "GET", headers: getAuthHeaders() },
    );
    if (!response.ok) {
      throw await readApiError(response, "Erro ao consultar anulação");
    }
    return response.json();
  },
};
