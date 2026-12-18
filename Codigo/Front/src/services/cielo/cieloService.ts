import { API_BASE_URL } from "@/config/api";
import { apiFetch } from "@/services/http/apiClient";
import {
  CieloEnvioError,
  type CieloImportacaoResponse,
  type CieloPrecisaConfirmar,
  type CieloRecebimentos,
} from "@/types/cielo/cieloType";
import { readApiError } from "@/utils/common/httpError";
import {
  getAuthHeaders,
  getAuthHeadersForFormData,
} from "@/utils/common/httpUtils";
import { sanitizeErrorMessage } from "@/utils/common/sanitizeErrorMessage";

const BASE_PATH = `${API_BASE_URL}/api/recebimentos-cartao`;

export const cieloService = {
  async consultar(signal?: AbortSignal): Promise<CieloRecebimentos> {
    const response = await apiFetch(BASE_PATH, {
      headers: getAuthHeaders(),
      signal,
    });
    if (!response.ok) {
      throw await readApiError(
        response,
        "Não foi possível carregar os dados. Tente de novo.",
      );
    }
    return await response.json();
  },

  /**
   * Envia os CSVs. Devolve `CieloPrecisaConfirmar` (409) quando o envio apagaria um período maior
   * que o novo, e lança `CieloEnvioError` com a lista de erros bloqueantes (422). Em qualquer erro
   * nada foi alterado no servidor.
   */
  async importar(
    arquivos: File[],
    confirmarSubstituicao: boolean,
  ): Promise<CieloImportacaoResponse | CieloPrecisaConfirmar> {
    const formData = new FormData();
    for (const arquivo of arquivos) {
      formData.append("arquivos", arquivo);
    }
    formData.append("confirmarSubstituicao", String(confirmarSubstituicao));

    const response = await apiFetch(`${BASE_PATH}/importar`, {
      method: "POST",
      headers: getAuthHeadersForFormData(),
      body: formData,
    });

    if (response.ok) {
      return await response.json();
    }

    const body = await response.json().catch(() => null);
    if (response.status === 409 && body?.precisaConfirmar === true) {
      return {
        precisaConfirmar: true,
        mensagem: sanitizeErrorMessage(
          String(body.message ?? body.mensagem ?? ""),
          "Já existe um envio para este período. Confirme para substituir.",
        ),
      };
    }
    if (response.status === 409) {
      throw new CieloEnvioError(
        sanitizeErrorMessage(
          body?.message ?? body?.mensagem,
          "Outro envio está em andamento. Tente novamente em instantes.",
        ),
      );
    }
    if (response.status === 422) {
      const erros: string[] = Array.isArray(body?.erros)
        ? body.erros
            .map((e: { mensagem?: unknown }) =>
              sanitizeErrorMessage(
                typeof e?.mensagem === "string" ? e.mensagem : "",
                "",
              ),
            )
            .filter(Boolean)
        : [];
      throw new CieloEnvioError(
        sanitizeErrorMessage(
          body?.message ?? body?.mensagem,
          "Não foi possível atualizar. Nada foi alterado.",
        ),
        erros,
      );
    }
    if (response.status === 403) {
      throw new CieloEnvioError("Você não tem permissão para enviar arquivos.");
    }
    throw new CieloEnvioError(
      "Algo deu errado e nada foi alterado. Tente de novo.",
    );
  },
};
