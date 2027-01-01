"use client";

import { API_BASE_URL } from "@/config/api";
import { apiFetch } from "@/services/http/apiClient";
import { HTTP_TIMEOUT_MS } from "@/services/http/transport";
import { readApiError } from "@/utils/common/httpError";
import { getAuthHeaders } from "@/utils/common/httpUtils";
import { IDEMPOTENCY_HEADER } from "@/utils/operation/idempotency";

export interface SicoobImportSummary {
  statementId: number;
  alreadyProcessed: boolean;
  periodStart: string;
  periodEnd: string;
  totalFetched: number;
  totalSaved: number;
  totalDuplicatedSkipped: number;
  totalEntradas: number;
  totalSaidas: number;
}

export interface BBImportSummary {
  statementId: number;
  alreadyProcessed: boolean;
  periodStart: string;
  periodEnd: string;
  totalFetched: number;
  totalSaved: number;
  totalDuplicatedSkipped: number;
  totalEntradas: number;
  totalSaidas: number;
}

export interface ImportOptions {
  /** Chave da operação (`Idempotency-Key`): a mesma em toda tentativa e consulta. */
  operationKey?: string;
  signal?: AbortSignal;
}

function importHeaders(options: ImportOptions): HeadersInit {
  return options.operationKey
    ? { ...getAuthHeaders(), [IDEMPOTENCY_HEADER]: options.operationKey }
    : getAuthHeaders();
}

export const statementApiService = {
  async importSicoob(
    mes: number,
    ano: number,
    diaInicial?: number,
    diaFinal?: number,
    options: ImportOptions = {},
  ): Promise<SicoobImportSummary> {
    const params = new URLSearchParams({ mes: String(mes), ano: String(ano) });
    if (diaInicial != null) params.append("diaInicial", String(diaInicial));
    if (diaFinal != null) params.append("diaFinal", String(diaFinal));

    const response = await apiFetch(
      `${API_BASE_URL}/statements/sicoob-api/import?${params.toString()}`,
      {
        method: "POST",
        headers: importHeaders(options),
        signal: options.signal,
        // Consulta o banco e gera o PDF antes de responder: prazo de transferência, não de escrita.
        timeoutMs: HTTP_TIMEOUT_MS.transfer,
      },
    );

    if (!response.ok) {
      throw await readApiError(response, "Erro ao buscar extrato do Sicoob");
    }

    return response.json();
  },

  async importBB(
    dataInicio: string,
    dataFim: string,
    options: ImportOptions = {},
  ): Promise<BBImportSummary> {
    const params = new URLSearchParams({ dataInicio, dataFim });

    const response = await apiFetch(
      `${API_BASE_URL}/statements/bb-api/import?${params.toString()}`,
      {
        method: "POST",
        headers: importHeaders(options),
        signal: options.signal,
        // Consulta o banco e gera o PDF antes de responder: prazo de transferência, não de escrita.
        timeoutMs: HTTP_TIMEOUT_MS.transfer,
      },
    );

    if (!response.ok) {
      throw await readApiError(response, "Erro ao buscar extrato do BB");
    }

    return response.json();
  },

  async downloadSicoobPdf(
    mes: number,
    ano: number,
    diaInicial?: number,
    diaFinal?: number,
  ): Promise<Blob> {
    const params = new URLSearchParams({ mes: String(mes), ano: String(ano) });
    if (diaInicial != null) params.append("diaInicial", String(diaInicial));
    if (diaFinal != null) params.append("diaFinal", String(diaFinal));

    const response = await apiFetch(
      `${API_BASE_URL}/statements/sicoob-api/export/pdf?${params.toString()}`,
      { timeoutMs: HTTP_TIMEOUT_MS.transfer, headers: getAuthHeaders() },
    );

    if (!response.ok) {
      throw await readApiError(response, "Erro ao baixar PDF do Sicoob");
    }

    return response.blob();
  },

  async downloadSicoobExcel(
    mes: number,
    ano: number,
    diaInicial?: number,
    diaFinal?: number,
  ): Promise<Blob> {
    const params = new URLSearchParams({ mes: String(mes), ano: String(ano) });
    if (diaInicial != null) params.append("diaInicial", String(diaInicial));
    if (diaFinal != null) params.append("diaFinal", String(diaFinal));

    const response = await apiFetch(
      `${API_BASE_URL}/statements/sicoob-api/export/excel?${params.toString()}`,
      { timeoutMs: HTTP_TIMEOUT_MS.transfer, headers: getAuthHeaders() },
    );

    if (!response.ok) {
      throw await readApiError(response, "Erro ao baixar Excel do Sicoob");
    }

    return response.blob();
  },

  async downloadBBPdf(dataInicio: string, dataFim: string): Promise<Blob> {
    const params = new URLSearchParams({ dataInicio, dataFim });

    const response = await apiFetch(
      `${API_BASE_URL}/statements/bb-api/export/pdf?${params.toString()}`,
      { timeoutMs: HTTP_TIMEOUT_MS.transfer, headers: getAuthHeaders() },
    );

    if (!response.ok) {
      throw await readApiError(response, "Erro ao baixar PDF do BB");
    }

    return response.blob();
  },

  async downloadBBExcel(dataInicio: string, dataFim: string): Promise<Blob> {
    const params = new URLSearchParams({ dataInicio, dataFim });

    const response = await apiFetch(
      `${API_BASE_URL}/statements/bb-api/export/excel?${params.toString()}`,
      { timeoutMs: HTTP_TIMEOUT_MS.transfer, headers: getAuthHeaders() },
    );

    if (!response.ok) {
      throw await readApiError(response, "Erro ao baixar Excel do BB");
    }

    return response.blob();
  },
};
