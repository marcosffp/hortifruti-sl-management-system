import { API_BASE_URL } from "@/config/api";
import { apiFetch } from "@/services/http/apiClient";
import { HTTP_TIMEOUT_MS } from "@/services/http/transport";
import { readApiError } from "@/utils/common/httpError";
import { getAuthHeaders } from "@/utils/common/httpUtils";

export const reportService = {
  async fetchMonthlyReport(startDate: string, endDate: string): Promise<Blob> {
    const response = await apiFetch(
      `${API_BASE_URL}/dashboard/icms-report/monthly/${encodeURIComponent(startDate)}/${encodeURIComponent(endDate)}`,
      { timeoutMs: HTTP_TIMEOUT_MS.transfer, headers: getAuthHeaders() },
    );
    if (!response.ok) {
      throw await readApiError(response, "Failed to fetch monthly report");
    }
    return await response.blob();
  },
};
