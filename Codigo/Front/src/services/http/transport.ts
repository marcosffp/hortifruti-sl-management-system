import { ApiTransportError, isAbortError } from "@/utils/common/httpError";
import { currentSessionSignal } from "./sessionEpoch";

/**
 * Camada de transporte: timeout, cancelamento e classificação de falhas. NÃO conhece autenticação
 * nem regras de domínio (isso é `apiClient.ts`), para que `authService` possa usá-la sem ciclo de
 * importação.
 */

/**
 * Tempos-limite por tipo de operação. Não existe um valor único: leitura comum é rápida, escrita
 * pode envolver provedores externos, e arquivos/lotes (PDF, XML, Excel, upload, emissão fiscal ou
 * de boleto) demoram mais.
 *
 * Semântica do prazo (`timeoutMs`):
 * - até os CABEÇALHOS: prazo total desde o envio;
 * - durante o CORPO: prazo de INATIVIDADE — cada leitura do corpo tem `timeoutMs` para entregar o
 *   próximo pedaço. Um download grande que progride nunca expira; um corpo travado expira.
 */
export const HTTP_TIMEOUT_MS = {
  /** GET/HEAD comuns (listagens, consultas). */
  read: 30_000,
  /** POST/PUT/PATCH/DELETE comuns. */
  write: 60_000,
  /** Arquivos grandes, exportações, uploads e operações com provedor externo. */
  transfer: 120_000,
} as const;

export interface TransportInit extends RequestInit {
  /** Prazo em ms (cabeçalhos: total; corpo: inatividade). `0` desliga (não usar sem justificativa). */
  timeoutMs?: number;
}

function defaultTimeoutFor(method: string, body: BodyInit | null | undefined) {
  if (body instanceof FormData) return HTTP_TIMEOUT_MS.transfer;
  return method === "GET" || method === "HEAD"
    ? HTTP_TIMEOUT_MS.read
    : HTTP_TIMEOUT_MS.write;
}

export function requestMethod(init?: RequestInit): string {
  return (init?.method ?? "GET").toUpperCase();
}

/**
 * `fetch` com prazo e cancelamento. Distingue as falhas:
 * - timeout -> `ApiTransportError` (kind `timeout`);
 * - cancelamento do chamador (`signal` abortado) -> o `AbortError` nativo, intacto;
 * - rede (`TypeError` do fetch) -> `ApiTransportError` (kind `network`);
 * - qualquer outra exceção segue sem alteração.
 * Nunca repete a requisição: política de retry é do `apiClient`.
 */
export async function transportFetch(
  input: RequestInfo | URL,
  init: TransportInit = {},
): Promise<Response> {
  const { timeoutMs, signal: callerSignal, ...rest } = init;
  const method = requestMethod(rest);

  if (callerSignal?.aborted) {
    throw callerSignal.reason ?? new DOMException("Aborted", "AbortError");
  }

  const controller = new AbortController();
  let timedOut = false;
  let timer: ReturnType<typeof setTimeout> | undefined;

  const relayAbort = () => controller.abort(callerSignal?.reason);
  callerSignal?.addEventListener("abort", relayAbort, { once: true });
  // Logout/novo login encerra a época da sessão: tudo o que estava em voo é cancelado.
  const epochSignal = currentSessionSignal();
  const relayEpochAbort = () => controller.abort(epochSignal.reason);
  epochSignal.addEventListener("abort", relayEpochAbort, { once: true });

  const timeout = timeoutMs ?? defaultTimeoutFor(method, rest.body);
  const disarm = () => {
    if (timer !== undefined) clearTimeout(timer);
    timer = undefined;
  };
  const arm = () => {
    disarm();
    if (timeout <= 0) return;
    timer = setTimeout(() => {
      timedOut = true;
      controller.abort(
        new DOMException("Tempo limite excedido", "TimeoutError"),
      );
    }, timeout);
  };
  /** Libera timer e vínculo com o sinal do chamador (sucesso, erro ou cancelamento). */
  const cleanup = () => {
    disarm();
    callerSignal?.removeEventListener("abort", relayAbort);
    epochSignal.removeEventListener("abort", relayEpochAbort);
  };
  /** Classifica uma falha (de cabeçalhos ou de corpo) nas categorias do cliente HTTP. */
  const classify = (error: unknown): unknown => {
    if (timedOut) return new ApiTransportError("timeout", method, error);
    if (callerSignal?.aborted || isAbortError(error)) return error;
    if (error instanceof TypeError) {
      return new ApiTransportError("network", method, error);
    }
    return error;
  };

  arm();
  let response: Response;
  try {
    response = await globalThis.fetch(input, {
      ...rest,
      signal: controller.signal,
    });
  } catch (error) {
    cleanup();
    throw classify(error);
  }
  disarm(); // cabeçalhos recebidos: o prazo do corpo é por leitura (abaixo)

  if (!response.body) {
    cleanup();
    return response;
  }

  return guardBody(response, {
    signal: controller.signal,
    arm,
    disarm,
    cleanup,
    classify,
  });
}

interface BodyGuard {
  signal: AbortSignal;
  arm: () => void;
  disarm: () => void;
  cleanup: () => void;
  classify: (error: unknown) => unknown;
}

/**
 * Devolve uma `Response` equivalente cujo corpo continua sob o controle do timeout e do
 * cancelamento. Os bytes passam direto (stream, sem buffering: arquivos grandes não vão para a
 * memória de uma vez) e são lidos só quando o consumidor pede (`highWaterMark: 0`).
 *
 * Cada leitura arma o prazo de inatividade; ao terminar, falhar ou ser cancelada, o timer e o
 * vínculo com o sinal do chamador são liberados. A corrida contra o sinal garante que a leitura
 * também aborte quando o corpo não observa o `AbortSignal` por conta própria.
 */
function guardBody(response: Response, guard: BodyGuard): Response {
  const reader = (response.body as ReadableStream<Uint8Array>).getReader();
  const aborted = new Promise<never>((_resolve, reject) => {
    const onAbort = () => reject(guard.signal.reason);
    if (guard.signal.aborted) onAbort();
    else guard.signal.addEventListener("abort", onAbort, { once: true });
  });
  aborted.catch(() => {}); // evita rejeição não tratada quando ninguém está lendo

  const stream = new ReadableStream<Uint8Array>(
    {
      async pull(controller) {
        guard.arm();
        try {
          const { done, value } = await Promise.race([reader.read(), aborted]);
          guard.disarm();
          if (done) {
            guard.cleanup();
            controller.close();
            return;
          }
          controller.enqueue(value);
        } catch (error) {
          const failure = guard.classify(error);
          guard.cleanup();
          reader.cancel(failure).catch(() => {});
          controller.error(failure);
        }
      },
      async cancel(reason) {
        guard.cleanup();
        await reader.cancel(reason).catch(() => {});
      },
    },
    { highWaterMark: 0 },
  );

  return new Response(stream, {
    status: response.status,
    statusText: response.statusText,
    headers: response.headers,
  });
}
