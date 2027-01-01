import { API_BASE_URL } from "@/config/api";
import { apiFetch } from "@/services/http/apiClient";
import { HTTP_TIMEOUT_MS } from "@/services/http/transport";
import type { NotaExtracaoResponse } from "@/types/purchase/notaExtracaoType";
import { readApiError } from "@/utils/common/httpError";

export type StatusCaptura =
  | "RECEBIDA"
  | "EXTRAINDO"
  | "PRONTA"
  | "ERRO"
  | "CONFIRMADA"
  | "DESCARTADA";

export interface CapturaPendente {
  id: number;
  status: StatusCaptura;
  extracao: NotaExtracaoResponse | null;
  mensagemErro: string | null;
  criadaEm: string;
}

export interface ConfirmarCapturaRequest {
  clientId: number;
  purchaseDate: string;
  items: { code: string; quantity: number; price: number }[];
}

/** Lançada quando o dispositivo (cookie httpOnly `device_token`) não está mais vinculado. */
export class CapturaSessaoExpiradaError extends Error {}

export const capturaNotaService = {
  /**
   * Usada tanto por quem já está logado normalmente (cookie de sessão) quanto por um
   * dispositivo pareado (cookie `device_token`) — em ambos os casos a autenticação vai só
   * pelo cookie `httpOnly`, nunca por header lido de `localStorage`.
   */
  async enviarFoto(file: File): Promise<void> {
    const formData = new FormData();
    formData.append("file", file);

    const response = await apiFetch(
      `${API_BASE_URL}/api/compras/notas/capturas`,
      {
        method: "POST",
        body: formData,
      },
    );

    if (response.status === 401) {
      throw new CapturaSessaoExpiradaError(
        "Este dispositivo foi desvinculado. Peça um novo pareamento no PC.",
      );
    }
    if (!response.ok) {
      throw await readApiError(response, "Falha ao enviar a foto.");
    }
  },

  async fetchPendentes(): Promise<CapturaPendente[]> {
    const response = await apiFetch(
      `${API_BASE_URL}/api/compras/notas/pendentes`,
      {},
    );
    if (!response.ok) {
      throw await readApiError(response, "Falha ao carregar a fila de notas.");
    }
    return await response.json();
  },

  async fetchImagem(capturaId: number): Promise<Blob> {
    const response = await apiFetch(
      `${API_BASE_URL}/api/compras/notas/pendentes/${capturaId}/imagem`,
      { timeoutMs: HTTP_TIMEOUT_MS.transfer },
    );
    if (!response.ok) {
      throw await readApiError(
        response,
        "Falha ao carregar a foto da captura.",
      );
    }
    return await response.blob();
  },

  async descartar(capturaId: number): Promise<void> {
    const response = await apiFetch(
      `${API_BASE_URL}/api/compras/notas/pendentes/${capturaId}/descartar`,
      { method: "POST" },
    );
    if (!response.ok) {
      throw await readApiError(response, "Falha ao descartar a captura.");
    }
  },

  async reprocessar(capturaId: number): Promise<void> {
    const response = await apiFetch(
      `${API_BASE_URL}/api/compras/notas/pendentes/${capturaId}/reprocessar`,
      { method: "POST" },
    );
    if (!response.ok) {
      throw await readApiError(response, "Falha ao reprocessar a captura.");
    }
  },

  /**
   * Preços oficiais confirmados do cliente pra essa data, indexados pelo código do produto no
   * catálogo (`FiscalProduct.code`) — usado na revisão pra sincronizar o preço de uma linha assim
   * que o cliente ou o produto do item é escolhido/corrigido manualmente na tela.
   */
  async buscarPrecosVigentes(
    clienteId: number,
    data: string,
  ): Promise<Record<string, number>> {
    const params = new URLSearchParams({ clienteId: String(clienteId), data });
    const response = await apiFetch(
      `${API_BASE_URL}/api/compras/notas/tabela-preco-vigente?${params.toString()}`,
      {},
    );
    if (!response.ok) {
      throw await readApiError(
        response,
        "Falha ao buscar a tabela de preços do cliente.",
      );
    }
    return await response.json();
  },

  async confirmar(
    capturaId: number,
    payload: ConfirmarCapturaRequest,
  ): Promise<void> {
    const response = await apiFetch(
      `${API_BASE_URL}/api/compras/notas/pendentes/${capturaId}/confirmar`,
      {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify(payload),
      },
    );
    if (!response.ok) {
      throw await readApiError(response, "Falha ao lançar a compra.");
    }
  },
};
