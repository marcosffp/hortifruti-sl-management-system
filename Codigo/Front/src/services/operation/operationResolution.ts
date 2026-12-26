import {
  type OperationItem,
  operationService,
} from "@/services/operation/operationService";
import { isAbortError, isApiError } from "@/utils/common/httpError";

/**
 * Descobre o que aconteceu com UM destinatário/alvo depois de uma resposta perdida, consultando o
 * estado persistido pelo backend com a MESMA chave da operação (nunca gera outra).
 *
 * - `settled`: o backend tem um desfecho (SUCCEEDED, FAILED, UNKNOWN ou CANCELLED);
 * - `notStarted`: o backend não chegou a processar este item (PENDING, ou operação ainda inexistente).
 *   Reenviar com a MESMA chave é seguro: o backend garante no máximo um envio por (chave, item), então
 *   uma requisição original atrasada e a nova nunca enviam as duas;
 * - `unverifiable`: não foi possível consultar — o resultado continua incerto, sem reenvio.
 */
export type Resolution =
  | { kind: "settled"; item: OperationItem }
  | { kind: "notStarted" }
  | { kind: "unverifiable" };

export interface ResolveOptions {
  signal?: AbortSignal;
  /** Esperas entre consultas enquanto o item está PROCESSING (envio ainda em curso no servidor). */
  delaysMs?: number[];
  sleep?: (ms: number, signal?: AbortSignal) => Promise<void>;
}

export const DEFAULT_RESOLVE_DELAYS_MS = [1_000, 2_000, 4_000, 8_000, 15_000];

export function sleepAbortable(
  ms: number,
  signal?: AbortSignal,
): Promise<void> {
  return new Promise((resolve, reject) => {
    if (signal?.aborted) {
      reject(signal.reason);
      return;
    }
    const onAbort = () => {
      clearTimeout(timer);
      reject(signal?.reason);
    };
    const timer = setTimeout(() => {
      signal?.removeEventListener("abort", onAbort);
      resolve();
    }, ms);
    signal?.addEventListener("abort", onAbort, { once: true });
  });
}

export async function resolveItem(
  operationId: string,
  recipient: string,
  options: ResolveOptions = {},
): Promise<Resolution> {
  const delays = options.delaysMs ?? DEFAULT_RESOLVE_DELAYS_MS;
  const sleep = options.sleep ?? sleepAbortable;

  for (let attempt = 0; ; attempt++) {
    let item: OperationItem | undefined;
    try {
      const status = await operationService.status(operationId, options.signal);
      item = status.items.find((i) => i.recipient === recipient);
    } catch (error) {
      if (isAbortError(error)) throw error;
      // 404: o backend não conhece a operação — a requisição original nunca chegou a criá-la.
      if (isApiError(error) && error.status === 404)
        return { kind: "notStarted" };
      return { kind: "unverifiable" };
    }

    if (!item || item.status === "PENDING") return { kind: "notStarted" };
    if (item.status !== "PROCESSING") return { kind: "settled", item };

    // Em processamento no servidor: espera um pouco e consulta de novo (consultar não reenvia).
    if (attempt >= delays.length) return { kind: "unverifiable" };
    await sleep(delays[attempt], options.signal);
  }
}
