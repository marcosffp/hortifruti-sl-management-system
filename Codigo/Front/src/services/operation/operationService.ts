import { API_BASE_URL_WITH_API_PREFIX } from "@/config/api";
import { apiFetch } from "@/services/http/apiClient";
import { readApiError } from "@/utils/common/httpError";

/** Contrato de `/api/operations` (backend: `OperationController`). */

export type OperationType =
  | "NOTIFICATION_CLIENT"
  | "NOTIFICATION_ACCOUNTING"
  | "STATEMENT_IMPORT";

export type OperationItemStatus =
  | "PENDING"
  | "PROCESSING"
  | "SUCCEEDED"
  | "FAILED"
  | "UNKNOWN"
  | "CANCELLED";

/** Estado agregado, derivado dos itens pelo backend a cada consulta. */
export type OperationState =
  | "PENDING"
  | "PROCESSING"
  | "SUCCEEDED"
  | "FAILED"
  | "UNKNOWN"
  | "PARTIAL"
  | "CANCELLED";

export interface OperationItem {
  recipient: string;
  status: OperationItemStatus;
  message: string | null;
  /** Resumo do resultado (ex.: `emailStatus`/`whatsappStatus`, ou o resumo da importação). */
  detail: Record<string, unknown> | null;
  finishedAt: string | null;
}

export interface OperationCounts {
  pending: number;
  processing: number;
  succeeded: number;
  failed: number;
  unknown: number;
  cancelled: number;
}

export interface OperationStatus {
  operationId: string;
  type: OperationType;
  state: OperationState;
  cancelRequested: boolean;
  counts: OperationCounts;
  items: OperationItem[];
  createdAt: string;
  updatedAt: string;
}

async function json<T>(response: Response, fallback: string): Promise<T> {
  if (!response.ok) throw await readApiError(response, fallback);
  return (await response.json()) as T;
}

export const operationService = {
  /** Registra o lote (cada destinatário PENDING). Idempotente. */
  async register(
    operationId: string,
    type: OperationType,
    recipients: string[],
    signal?: AbortSignal,
  ): Promise<OperationStatus> {
    const response = await apiFetch(
      `${API_BASE_URL_WITH_API_PREFIX}/operations`,
      {
        method: "POST",
        body: JSON.stringify({ operationId, type, recipients }),
        signal,
      },
    );
    return json(response, "Erro ao registrar a operação");
  },

  /** Estado real e resultado por destinatário. Leitura: nunca dispara um envio. */
  async status(
    operationId: string,
    signal?: AbortSignal,
  ): Promise<OperationStatus> {
    const response = await apiFetch(
      `${API_BASE_URL_WITH_API_PREFIX}/operations/${operationId}`,
      { signal },
    );
    return json(response, "Erro ao consultar a operação");
  },

  /**
   * Cancela o que AINDA NÃO foi processado. O backend devolve o estado real: itens em processamento
   * ou já concluídos continuam como estavam (uma mensagem enviada não é retirada).
   */
  async cancel(operationId: string): Promise<OperationStatus> {
    const response = await apiFetch(
      `${API_BASE_URL_WITH_API_PREFIX}/operations/${operationId}/cancel`,
      { method: "POST" },
    );
    return json(response, "Erro ao cancelar a operação");
  },
};

/** Item sem mais mudança por envio: não há o que esperar nem cancelar. */
export function isItemSettled(status: OperationItemStatus): boolean {
  return status !== "PENDING" && status !== "PROCESSING";
}
