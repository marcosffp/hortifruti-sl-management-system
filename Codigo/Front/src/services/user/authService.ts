"use client";

import { API_BASE_URL } from "@/config/api";
import {
  currentSessionEpoch,
  invalidateSession,
} from "@/services/http/sessionEpoch";
import { transportFetch } from "@/services/http/transport";
import { logError } from "@/utils/common/logger";
import { sanitizeErrorMessage } from "@/utils/common/sanitizeErrorMessage";

export interface AuthRequest {
  username: string;
  password: string;
}

export interface AuthUser {
  id: number;
  username: string;
  name: string;
  roles: string[];
  environment: string;
  /**
   * `true` enquanto a conta usa uma senha temporária (administrador criado no bootstrap). O backend
   * responde 403 `PASSWORD_CHANGE_REQUIRED` a todas as rotas, exceto `GET /auth/me` e `PUT /users`,
   * até a senha ser trocada (ver SecurityFilter#isPasswordChangeAllowedPath).
   */
  mustChangePassword: boolean;
}

/**
 * retryAfter (segundos) vem preenchido quando o backend recusa o login por lockout
 * (proteção contra brute-force) — usado para desabilitar o botão de login até o
 * bloqueio expirar, sem expor "conta bloqueada" como texto para o usuário.
 */
export class LoginError extends Error {
  retryAfter?: number;
  /** Status HTTP da recusa: distingue credenciais inválidas (4xx) de backend com problema (5xx). */
  status?: number;

  constructor(message: string, retryAfter?: number, status?: number) {
    super(message);
    this.name = "LoginError";
    this.retryAfter = retryAfter;
    this.status = status;
  }
}

/**
 * Resultado de `me()`/`refresh()` — deliberadamente com três estados, não um booleano/`null`.
 * Colapsar "sem sessão" e "backend indisponível" no mesmo valor falsy foi o bug central da
 * auditoria de sessão/autenticação (achado F1): um 503/timeout durante um cold start do Railway
 * virava, na prática, "usuário deslogado". Aqui:
 * - "authenticated": sessão válida, veio usuário.
 * - "unauthenticated": o backend respondeu e disse explicitamente que não há sessão válida
 *   (`/auth/me` sem token retorna 200 com corpo `null`; token inválido/expirado retorna 401 — ver
 *   TokenException.getHttpStatus() no backend). Só aqui vale a pena desistir e mandar pro login.
 * - "unavailable": qualquer outra coisa (5xx, 429, erro de rede/timeout) — o chamador deve tratar
 *   como "tente de novo depois", nunca como logout.
 */
export type SessionCheckResult =
  | { status: "authenticated"; user: AuthUser }
  | { status: "unauthenticated" }
  | { status: "unavailable" };

/** Requisição compartilhada + a época da sessão em que nasceu (outra época nunca a reaproveita). */
interface Pending {
  epoch: number;
  promise: Promise<SessionCheckResult>;
}
let pendingMeRequest: Pending | null = null;
let pendingRefreshRequest: Pending | null = null;
/**
 * Quantos refreshes terminaram COM SUCESSO nesta página. O `apiClient` guarda o valor antes de enviar
 * uma requisição: se, quando o 401 dela chega, o contador já mudou, outra requisição renovou a sessão
 * no meio (o cookie novo já está no navegador) e basta repetir, sem rotacionar o refresh token de novo.
 */
let refreshSuccessCount = 0;

/**
 * Resposta de uma sessão já encerrada (logout ou novo login no meio): nunca autentica. Devolve
 * "sem sessão" para que ninguém restaure, nem renove, uma sessão que o usuário encerrou.
 */
function dropIfStale(
  startedIn: number,
  result: SessionCheckResult,
): SessionCheckResult {
  return startedIn === currentSessionEpoch()
    ? result
    : { status: "unauthenticated" };
}

async function parseSessionResponse(
  response: Response,
): Promise<SessionCheckResult> {
  if (response.status === 401) return { status: "unauthenticated" };
  if (!response.ok) return { status: "unavailable" };

  const user = await response.json().catch(() => null);
  return user
    ? { status: "authenticated", user }
    : { status: "unauthenticated" };
}

export const authService = {
  async login(credentials: AuthRequest): Promise<AuthUser | null> {
    // Um novo login encerra a época anterior: respostas pendentes da sessão antiga não chegam ao novo.
    invalidateSession();
    try {
      const response = await transportFetch(`${API_BASE_URL}/auth`, {
        method: "POST",
        credentials: "include",
        headers: {
          "Content-Type": "application/json",
        },
        body: JSON.stringify(credentials),
      });

      if (!response.ok) {
        const errorData = await response.json().catch(() => ({}));
        const fallback = `Erro ao fazer login: ${response.status}`;
        throw new LoginError(
          sanitizeErrorMessage(errorData.message || errorData.erro, fallback),
          typeof errorData.retryAfter === "number"
            ? errorData.retryAfter
            : undefined,
          response.status,
        );
      }

      // O 2xx só prova que as credenciais foram aceitas; quem decide se há sessão é `/auth/me`
      // (FRONT-019). Um corpo ilegível não pode transformar um login aceito em falha.
      return (await response.json().catch(() => null)) as AuthUser | null;
    } catch (error) {
      logError("Falha ao fazer login:", error);
      throw error;
    }
  },

  /** GET /auth/me sempre responde (200 com usuário, 200 com `null`, ou 401) — nunca precisa de
   * corpo de erro especial: qualquer outra coisa (5xx, 429, erro de rede) é indisponibilidade. */
  async me(options: { fresh?: boolean } = {}): Promise<SessionCheckResult> {
    // Requisições simultâneas compartilham a mesma resposta, EXCETO quando o chamador precisa de
    // uma consulta feita depois de um evento (ex.: logo após o POST de login). Reaproveitar uma
    // consulta iniciada ANTES do login devolveria "sem sessão" e invalidaria um login válido.
    const epoch = currentSessionEpoch();
    if (
      !options.fresh &&
      pendingMeRequest &&
      pendingMeRequest.epoch === epoch
    ) {
      return pendingMeRequest.promise;
    }

    const request: Promise<SessionCheckResult> = (async () => {
      try {
        const response = await transportFetch(`${API_BASE_URL}/auth/me`, {
          method: "GET",
          credentials: "include",
        });

        return dropIfStale(epoch, await parseSessionResponse(response));
      } catch {
        return { status: "unavailable" } as const;
      }
    })();

    const entry: Pending = { epoch, promise: request };
    pendingMeRequest = entry;
    // `request` nunca rejeita (os erros viram "unavailable"). Libera o compartilhamento ao concluir,
    // sem apagar uma consulta mais nova (`fresh`) que tenha ocupado o lugar.
    void request.then(() => {
      if (pendingMeRequest === entry) pendingMeRequest = null;
    });
    return request;
  },

  /** Contador de refreshes bem-sucedidos (ver `refreshSuccessCount`). */
  refreshSuccessCount(): number {
    return refreshSuccessCount;
  },

  async refresh(): Promise<SessionCheckResult> {
    const epoch = currentSessionEpoch();
    if (pendingRefreshRequest && pendingRefreshRequest.epoch === epoch) {
      return pendingRefreshRequest.promise;
    }

    let promise!: Promise<SessionCheckResult>;
    promise = (async () => {
      try {
        const response = await transportFetch(`${API_BASE_URL}/auth/refresh`, {
          method: "POST",
          credentials: "include",
        });

        const result = dropIfStale(epoch, await parseSessionResponse(response));
        if (result.status === "authenticated") refreshSuccessCount += 1;
        return result;
      } catch {
        return { status: "unavailable" } as const;
      } finally {
        if (pendingRefreshRequest?.promise === promise) {
          pendingRefreshRequest = null;
        }
      }
    })();

    pendingRefreshRequest = { epoch, promise };
    return promise;
  },

  async logout() {
    // Antes de qualquer coisa: cancela o que está em voo (inclusive um refresh, cujo Set-Cookie
    // recriaria a sessão) e invalida respostas tardias. O POST de logout já nasce na nova época.
    invalidateSession();
    try {
      await transportFetch(`${API_BASE_URL}/auth/logout`, {
        method: "POST",
        credentials: "include",
      });
    } catch (error) {
      logError("Falha ao encerrar sessão no servidor:", error);
    } finally {
      window.location.href = "/";
    }
  },
};
