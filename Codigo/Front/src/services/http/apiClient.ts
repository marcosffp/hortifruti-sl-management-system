import { API_BASE_URL } from "@/config/api";
import { authService } from "@/services/user/authService";
import {
  ApiTransportError,
  InvalidResponseError,
  readApiError,
} from "@/utils/common/httpError";
import { currentSessionEpoch, staleSessionError } from "./sessionEpoch";
import {
  HTTP_TIMEOUT_MS,
  requestMethod,
  type TransportInit,
  transportFetch,
} from "./transport";

/**
 * Cliente HTTP da API. Substitui a antiga sobrescrita global de `window.fetch`
 * (`fetchInterceptor`): o comportamento é o mesmo, mas EXPLÍCITO — só quem chama `apiFetch` (os
 * serviços) é afetado; `window.fetch`, o `fetch` do Next.js e bibliotecas externas ficam intactos.
 *
 * Responsabilidades (transporte; regras de domínio ficam nos serviços):
 * - `credentials: "include"` nas URLs da API (cookie HttpOnly) e `Content-Type` JSON em corpo texto;
 * - timeout e cancelamento (ver `transport.ts`);
 * - 401 de rota da API -> UM refresh de sessão (ou nenhum, se outra requisição já renovou a sessão
 *   enquanto esta estava em voo) e UMA repetição da requisição original;
 * - repetição automática SOMENTE de GET que falhou por erro de rede (nunca de escrita);
 * - 403 `PASSWORD_CHANGE_REQUIRED` -> evento para a UI, sem refresh.
 */

const AUTH_BYPASS_PATHS = [
  "/auth",
  "/auth/refresh",
  "/auth/logout",
  "/auth/me",
];

/**
 * Atraso entre tentativas quando o GET falha por erro de rede (ex.: backend do Railway acordando de
 * uma hibernação). Só GET: repetir uma escrita que pode já ter chegado ao servidor arriscaria
 * duplicar o efeito (ex.: emitir o mesmo boleto duas vezes). Timeout e cancelamento NÃO são
 * repetidos.
 */
const NETWORK_RETRY_DELAYS_MS = [500, 1500];

/** Evento disparado quando o backend recusa uma chamada por senha temporária pendente. */
export const PASSWORD_CHANGE_REQUIRED_EVENT = "auth:password-change-required";
const PASSWORD_CHANGE_REQUIRED_CODE = "PASSWORD_CHANGE_REQUIRED";

let redirecting = false;

function isApiUrl(url: string): boolean {
  return url.startsWith(API_BASE_URL);
}

function isAuthBypassUrl(url: string): boolean {
  return AUTH_BYPASS_PATHS.some((path) => url === `${API_BASE_URL}${path}`);
}

function redirectToLogin() {
  if (redirecting || window.location.pathname === "/login") return;
  redirecting = true;
  window.location.href = "/login";
}

/** Espera `ms`, mas acorda (rejeitando) se o chamador cancelar nesse intervalo. */
function sleep(ms: number, signal?: AbortSignal | null): Promise<void> {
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

async function fetchWithNetworkRetry(
  url: string,
  init: TransportInit,
): Promise<Response> {
  const retryable = requestMethod(init) === "GET";

  for (let attempt = 0; ; attempt++) {
    try {
      return await transportFetch(url, init);
    } catch (error) {
      const networkFailure =
        error instanceof ApiTransportError && error.kind === "network";
      if (
        !retryable ||
        !networkFailure ||
        attempt >= NETWORK_RETRY_DELAYS_MS.length
      ) {
        throw error;
      }
      await sleep(NETWORK_RETRY_DELAYS_MS[attempt], init.signal);
    }
  }
}

/**
 * 403 com `code: PASSWORD_CHANGE_REQUIRED` não é falta de permissão: a conta precisa trocar a senha
 * temporária. Em vez de refresh (inútil), avisa o `AuthContext`, que reconsulta `/auth/me` e leva
 * à tela de troca. A resposta original é devolvida intacta.
 */
async function notifyIfPasswordChangeRequired(response: Response) {
  try {
    const body: unknown = await response.clone().json();
    const code = (body as { code?: unknown } | null)?.code;
    if (code === PASSWORD_CHANGE_REQUIRED_CODE) {
      window.dispatchEvent(new CustomEvent(PASSWORD_CHANGE_REQUIRED_EVENT));
    }
  } catch {
    // Corpo vazio ou não-JSON: é um 403 comum.
  }
}

function withDefaults(url: string, init: TransportInit): TransportInit {
  if (!isApiUrl(url)) return init;
  const headers = new Headers(init.headers);
  if (typeof init.body === "string" && !headers.has("Content-Type")) {
    headers.set("Content-Type", "application/json");
  }
  return { credentials: "include", ...init, headers };
}

/**
 * `fetch` da API. Mesma assinatura e mesmo retorno (`Response`) do `fetch`, mais `timeoutMs`.
 * Aceita `signal` para cancelamento (desmontagem, consulta substituída, ação do usuário).
 *
 * Falhas sem resposta HTTP lançam `ApiTransportError` (rede/timeout); cancelamento lança o
 * `AbortError` nativo. Respostas HTTP não-2xx NÃO lançam aqui: o serviço decide (ver `apiJson`).
 */
export async function apiFetch(
  url: string,
  init: TransportInit = {},
): Promise<Response> {
  const prepared = withDefaults(url, init);
  const epoch = currentSessionEpoch();
  const refreshesBefore = authService.refreshSuccessCount();
  const response = await fetchWithNetworkRetry(url, prepared);

  if (!isApiUrl(url)) return response;
  // Resposta de uma sessão já encerrada (logout ou novo login no meio): nada dela é aproveitado —
  // nem refresh, nem repetição, nem redirecionamento. É cancelamento, como um `abort()`.
  if (currentSessionEpoch() !== epoch) throw staleSessionError();

  if (response.status === 403) {
    await notifyIfPasswordChangeRequired(response);
    return response;
  }
  if (isAuthBypassUrl(url) || response.status !== 401) return response;

  // Consulta abandonada durante a espera do 401: não gasta uma rotação de refresh por ela.
  if (prepared.signal?.aborted) {
    throw prepared.signal.reason ?? new DOMException("Aborted", "AbortError");
  }

  // Outra requisição renovou a sessão enquanto esta estava em voo (dois consumidores do mesmo 401,
  // ex.: saldo do header e do dashboard): o cookie novo já está no navegador, então só repete —
  // sem um segundo refresh, que rotacionaria o refresh token à toa. Ainda é UMA repetição só.
  if (authService.refreshSuccessCount() !== refreshesBefore) {
    return fetchWithNetworkRetry(url, prepared);
  }

  const session = await authService.refresh();
  if (currentSessionEpoch() !== epoch) throw staleSessionError();
  if (session.status === "authenticated") {
    // Única repetição: se der 401 de novo, devolve-o (sem novo refresh, sem laço).
    return fetchWithNetworkRetry(url, prepared);
  }
  if (session.status === "unauthenticated") redirectToLogin();
  // "unavailable": indisponibilidade momentânea do backend, não problema de sessão — devolve o 401
  // original em vez de deslogar.
  return response;
}

/** Corpo JSON -> `string` + cabeçalho, sem o serviço repetir `JSON.stringify`/`Content-Type`. */
export function jsonBody(value: unknown): Pick<RequestInit, "body"> {
  return { body: JSON.stringify(value) };
}

/**
 * Executa e devolve o JSON. Não-2xx -> `ApiError` (mensagem do backend, `requestId`, `retryAfter`).
 * Corpo vazio (204 ou sem conteúdo) -> `undefined`. Corpo que não é JSON -> `InvalidResponseError`.
 */
export async function apiJson<T>(
  url: string,
  fallbackMessage: string,
  init: TransportInit = {},
): Promise<T> {
  const response = await apiFetch(url, init);
  if (!response.ok) throw await readApiError(response, fallbackMessage);

  const text = await response.text();
  if (text.trim() === "") return undefined as T;
  try {
    return JSON.parse(text) as T;
  } catch (cause) {
    throw new InvalidResponseError("Resposta inválida do servidor.", { cause });
  }
}

/** Executa e devolve o corpo como texto (respostas não-JSON). */
export async function apiText(
  url: string,
  fallbackMessage: string,
  init: TransportInit = {},
): Promise<string> {
  const response = await apiFetch(url, init);
  if (!response.ok) throw await readApiError(response, fallbackMessage);
  return response.text();
}

/**
 * Executa e devolve um arquivo. Corpo vazio é erro (`InvalidResponseError`): baixar um arquivo de
 * 0 bytes como se fosse o documento é pior que avisar. O prazo padrão é o de transferência.
 */
export async function apiBlob(
  url: string,
  fallbackMessage: string,
  init: TransportInit = {},
): Promise<Blob> {
  const response = await apiFetch(url, {
    timeoutMs: HTTP_TIMEOUT_MS.transfer,
    ...init,
  });
  if (!response.ok) throw await readApiError(response, fallbackMessage);
  const blob = await response.blob();
  if (blob.size === 0) {
    throw new InvalidResponseError("O servidor retornou um arquivo vazio.");
  }
  return blob;
}
