import { API_BASE_URL } from "@/config/api";
import { apiFetch } from "@/services/http/apiClient";
import { HTTP_TIMEOUT_MS } from "@/services/http/transport";
import type { FiscalNoteXmlStorageResponse } from "@/types/invoice/fiscalNoteXmlStorageType";
import { downloadBlob, MIME_TYPES } from "@/utils/common/fileDownload";
import { readApiError } from "@/utils/common/httpError";
import { getAuthHeaders } from "@/utils/common/httpUtils";

export const fiscalNoteXmlStorageService = {
  async getByPeriod(
    startDate: string,
    endDate: string,
  ): Promise<FiscalNoteXmlStorageResponse[]> {
    const params = new URLSearchParams({ startDate, endDate });
    const response = await apiFetch(
      `${API_BASE_URL}/invoices/xml-storage?${params.toString()}`,
      { method: "GET", headers: getAuthHeaders() },
    );
    if (!response.ok) {
      throw await readApiError(response, "Erro ao buscar XMLs");
    }
    return response.json();
  },

  async downloadXml(ref: string, nfNumber: string): Promise<void> {
    const response = await apiFetch(
      `${API_BASE_URL}/invoices/xml-storage/${encodeURIComponent(ref)}/download`,
      {
        timeoutMs: HTTP_TIMEOUT_MS.transfer,
        method: "GET",
        headers: getAuthHeaders(),
      },
    );
    if (!response.ok) {
      throw await readApiError(response, "Erro ao baixar XML");
    }
    const blob = await response.blob();
    downloadBlob(blob, `${nfNumber}.xml`, { mimeType: MIME_TYPES.xml });
  },
};
