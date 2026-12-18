import { API_BASE_URL } from "@/config/api";
import { apiFetch } from "@/services/http/apiClient";
import type { ConversaoCaixaImportResponse } from "@/types/product/conversaoCaixaType";
import { readApiError } from "@/utils/common/httpError";
import { getAuthHeadersForFormData } from "@/utils/common/httpUtils";

export const conversaoCaixaService = {
  async importar(file: File): Promise<ConversaoCaixaImportResponse> {
    const formData = new FormData();
    formData.append("file", file);

    const response = await apiFetch(
      `${API_BASE_URL}/api/produtos/conversao-caixa/importar`,
      {
        method: "POST",
        headers: getAuthHeadersForFormData(),
        body: formData,
      },
    );

    if (!response.ok) {
      throw await readApiError(
        response,
        "Falha ao importar o arquivo de conversão.",
      );
    }

    return await response.json();
  },
};
