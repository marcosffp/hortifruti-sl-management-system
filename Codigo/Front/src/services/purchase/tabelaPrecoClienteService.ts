import { API_BASE_URL } from "@/config/api";
import { apiFetch } from "@/services/http/apiClient";
import { HTTP_TIMEOUT_MS } from "@/services/http/transport";
import type {
  TabelaPrecoClienteResponse,
  TabelaPrecoClienteResumo,
  TabelaPrecoImportResponse,
} from "@/types/purchase/tabelaPrecoClienteType";
import { readApiError } from "@/utils/common/httpError";
import {
  getAuthHeaders,
  getAuthHeadersForFormData,
} from "@/utils/common/httpUtils";

const BASE_PATH = `${API_BASE_URL}/api/compras/tabelas-preco-cliente`;

export const tabelaPrecoClienteService = {
  async importar(
    clienteId: number,
    file: File,
  ): Promise<TabelaPrecoImportResponse> {
    const formData = new FormData();
    formData.append("file", file);

    const response = await apiFetch(
      `${BASE_PATH}/clientes/${clienteId}/importar`,
      {
        method: "POST",
        headers: getAuthHeadersForFormData(),
        body: formData,
      },
    );

    if (!response.ok) {
      throw await readApiError(
        response,
        "Falha ao importar a tabela de preços.",
      );
    }
    return await response.json();
  },

  async buscarTabela(
    tabelaId: number,
    signal?: AbortSignal,
  ): Promise<TabelaPrecoClienteResponse> {
    const response = await apiFetch(`${BASE_PATH}/${tabelaId}`, {
      headers: getAuthHeaders(),
      signal,
    });
    if (!response.ok) {
      throw await readApiError(
        response,
        "Falha ao carregar a tabela de preços.",
      );
    }
    return await response.json();
  },

  async listarPorCliente(
    clienteId: number,
    signal?: AbortSignal,
  ): Promise<TabelaPrecoClienteResumo[]> {
    const response = await apiFetch(`${BASE_PATH}/clientes/${clienteId}`, {
      headers: getAuthHeaders(),
      signal,
    });
    if (!response.ok) {
      throw await readApiError(
        response,
        "Falha ao carregar o histórico de tabelas.",
      );
    }
    return await response.json();
  },

  async confirmarItem(
    tabelaId: number,
    itemId: number,
    fiscalProductCode: string,
  ): Promise<TabelaPrecoClienteResponse> {
    const response = await apiFetch(
      `${BASE_PATH}/${tabelaId}/itens/${itemId}/confirmar`,
      {
        method: "POST",
        headers: getAuthHeaders(),
        body: JSON.stringify({ fiscalProductCode }),
      },
    );
    if (!response.ok) {
      throw await readApiError(response, "Falha ao confirmar o item.");
    }
    return await response.json();
  },

  async marcarSemCorrespondencia(
    tabelaId: number,
    itemId: number,
  ): Promise<TabelaPrecoClienteResponse> {
    const response = await apiFetch(
      `${BASE_PATH}/${tabelaId}/itens/${itemId}/sem-correspondencia`,
      { method: "POST", headers: getAuthHeaders() },
    );
    if (!response.ok) {
      throw await readApiError(
        response,
        "Falha ao marcar o item como sem correspondência.",
      );
    }
    return await response.json();
  },

  async confirmarEmLote(tabelaId: number): Promise<number> {
    const response = await apiFetch(`${BASE_PATH}/${tabelaId}/confirmar-lote`, {
      method: "POST",
      headers: getAuthHeaders(),
    });
    if (!response.ok) {
      throw await readApiError(response, "Falha na confirmação em lote.");
    }
    return await response.json();
  },

  async confirmarTabela(tabelaId: number): Promise<TabelaPrecoClienteResponse> {
    const response = await apiFetch(`${BASE_PATH}/${tabelaId}/confirmar`, {
      method: "POST",
      headers: getAuthHeaders(),
    });
    if (!response.ok) {
      throw await readApiError(
        response,
        "Falha ao confirmar a tabela de preços.",
      );
    }
    return await response.json();
  },

  async duplicar(
    tabelaId: number,
    competenciaMes: number,
    competenciaAno: number,
  ): Promise<TabelaPrecoClienteResponse> {
    const response = await apiFetch(`${BASE_PATH}/${tabelaId}/duplicar`, {
      method: "POST",
      headers: getAuthHeaders(),
      body: JSON.stringify({ competenciaMes, competenciaAno }),
    });
    if (!response.ok) {
      throw await readApiError(
        response,
        "Falha ao duplicar a tabela de preços.",
      );
    }
    return await response.json();
  },

  async exportarCsv(tabelaId: number): Promise<Blob> {
    const response = await apiFetch(`${BASE_PATH}/${tabelaId}/exportar/csv`, {
      timeoutMs: HTTP_TIMEOUT_MS.transfer,
    });
    if (!response.ok) {
      throw await readApiError(response, "Falha ao exportar o CSV.");
    }
    return await response.blob();
  },

  async exportarPdf(tabelaId: number): Promise<Blob> {
    const response = await apiFetch(`${BASE_PATH}/${tabelaId}/exportar/pdf`, {
      timeoutMs: HTTP_TIMEOUT_MS.transfer,
    });
    if (!response.ok) {
      throw await readApiError(response, "Falha ao exportar o PDF.");
    }
    return await response.blob();
  },
};
