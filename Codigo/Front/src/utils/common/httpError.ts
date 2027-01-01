import { sanitizeErrorMessage } from "@/utils/common/sanitizeErrorMessage";

/**
 * Corpo de erro do backend. O contrato atual (GlobalExceptionHandler e SecurityErrorResponses) é
 * `{ error, message, timestamp, requestId }`; os campos legados `erro` e `mensagem` (e `code`, na
 * troca de senha obrigatória) ainda são enviados por alguns caminhos, então também são lidos.
 */
export interface BackendErrorBody {
  error?: string;
  message?: string;
  erro?: string;
  mensagem?: string;
  code?: string;
  requestId?: string;
  retryAfter?: number;
}

/**
 * Mensagens de negócio do backend podem ser longas (ex.: a de emissão de boleto com desfecho incerto,
 * cuja parte final diz para NÃO emitir de novo). O limite padrão de 300 caracteres as descartaria.
 */
const MAX_BACKEND_MESSAGE_LENGTH = 600;

/** Erro de uma resposta HTTP não-2xx, preservando status, código e mensagem do backend. */
export class ApiError extends Error {
  readonly status: number;
  /** Código de máquina do backend (ex.: `PASSWORD_CHANGE_REQUIRED`), quando existir. */
  readonly code?: string;
  readonly requestId?: string;
  readonly retryAfter?: number;
  /** `true` quando a mensagem veio do backend (e não do texto de fallback). */
  readonly fromBackend: boolean;

  constructor(
    message: string,
    status: number,
    extra: {
      code?: string;
      requestId?: string;
      retryAfter?: number;
      fromBackend?: boolean;
    } = {},
  ) {
    super(message);
    this.name = "ApiError";
    this.status = status;
    this.code = extra.code;
    this.requestId = extra.requestId;
    this.retryAfter = extra.retryAfter;
    this.fromBackend = extra.fromBackend ?? false;
  }
}

/** Status de gateway/infraestrutura: a resposta veio do proxy, não da aplicação. */
const GATEWAY_STATUSES = new Set([408, 502, 503, 504]);

/**
 * `true` quando a falha HTTP foi do CAMINHO até o backend, e não uma recusa da aplicação: o backend
 * pode ter concluído (ou estar concluindo) a operação, então o resultado é INCERTO, não uma falha.
 *
 * - 408/502/503/504: gateway ou timeout de infraestrutura;
 * - qualquer 5xx SEM corpo de erro do backend: é o proxy do Next devolvendo `500 Internal Server
 *   Error` em texto puro quando a conexão com o backend cai ou expira (`ECONNRESET`, proxyTimeout).
 *   Um 500 da própria aplicação traz JSON com mensagem (`fromBackend`) e segue sendo falha confirmada.
 */
export function isGatewayFailure(error: ApiError): boolean {
  return (
    GATEWAY_STATUSES.has(error.status) ||
    (error.status >= 500 && !error.fromBackend)
  );
}

export function isApiError(error: unknown): error is ApiError {
  return error instanceof ApiError;
}

interface ReadBodyResult {
  json: BackendErrorBody | null;
  text: string;
}

async function readBody(response: Response): Promise<ReadBodyResult> {
  let text = "";
  try {
    text = await response.clone().text();
  } catch {
    return { json: null, text: "" };
  }
  try {
    const body: unknown = JSON.parse(text);
    return {
      json:
        body && typeof body === "object" ? (body as BackendErrorBody) : null,
      text,
    };
  } catch {
    // Sem corpo, ou corpo que não é JSON (HTML de proxy, texto puro): só o fallback (ou o texto,
    // quando o chamador pediu `plainText`).
    return { json: null, text };
  }
}

/**
 * Extrai a mensagem útil do corpo de erro (`message` > `mensagem` > `erro`), descartando texto que
 * parece stack trace/HTML (ver `sanitizeErrorMessage`). `error` NÃO é usado como mensagem: no
 * contrato atual ele é só o título curto ("Erro de validação"), não a explicação.
 */
export function pickBackendMessage(
  body: BackendErrorBody | null,
): string | null {
  if (!body) return null;
  const raw = [body.message, body.mensagem, body.erro].find(
    (value): value is string =>
      typeof value === "string" && value.trim() !== "",
  );
  if (!raw) return null;
  const sanitized = sanitizeErrorMessage(raw, "", MAX_BACKEND_MESSAGE_LENGTH);
  return sanitized || null;
}

/**
 * Converte uma resposta não-2xx em `ApiError`. A mensagem é a do backend quando houver; caso
 * contrário `"<fallback> (HTTP <status>)"` — o status nunca se perde. Não consome o corpo da
 * resposta original (usa `clone()`), então quem chamou ainda pode lê-lo.
 */
export async function readApiError(
  response: Response,
  fallback: string,
  options: { plainText?: boolean } = {},
): Promise<ApiError> {
  const { json: body, text } = await readBody(response);
  // `plainText`: endpoints cujo erro é texto puro (ex.: cancelamento de boleto avulso). O texto
  // passa por `sanitizeErrorMessage`, que descarta HTML/stack trace.
  const plain =
    options.plainText && !body
      ? sanitizeErrorMessage(text, "", MAX_BACKEND_MESSAGE_LENGTH)
      : "";
  const backendMessage = pickBackendMessage(body) ?? (plain || null);
  return new ApiError(
    backendMessage ?? `${fallback} (HTTP ${response.status})`,
    response.status,
    {
      code: typeof body?.code === "string" ? body.code : undefined,
      requestId:
        typeof body?.requestId === "string" ? body.requestId : undefined,
      retryAfter:
        typeof body?.retryAfter === "number" ? body.retryAfter : undefined,
      fromBackend: backendMessage !== null,
    },
  );
}

/**
 * Só a mensagem (backend, ou o `fallback` exato, sem sufixo de status). Para serviços cujas telas
 * já têm texto próprio de fallback e só precisam do texto a exibir.
 */
export async function readErrorMessage(
  response: Response,
  fallback: string,
): Promise<string> {
  return pickBackendMessage((await readBody(response)).json) ?? fallback;
}

/**
 * Falha de transporte (sem resposta HTTP) classificada por `transportFetch`:
 * - `network`: conexão recusada, DNS, CORS, rede fora;
 * - `timeout`: o tempo-limite da requisição expirou antes da resposta.
 * Cancelamento intencional (`AbortController`) NÃO vira `ApiTransportError`: é propagado como o
 * `AbortError` nativo, porque não é falha de comunicação (ver `isAbortError`).
 */
export type TransportFailureKind = "network" | "timeout";

export class ApiTransportError extends Error {
  readonly kind: TransportFailureKind;
  readonly method: string;
  /**
   * `true` em requisições que não são leitura (POST/PUT/PATCH/DELETE): o servidor pode ter recebido
   * e processado a escrita mesmo sem a resposta chegar. A tela deve pedir verificação, nunca
   * incentivar reenvio, e o cliente HTTP nunca repete a escrita sozinho.
   */
  readonly outcomeUncertain: boolean;

  constructor(kind: TransportFailureKind, method: string, cause?: unknown) {
    const causeMessage = cause instanceof Error ? cause.message : "";
    super(
      kind === "timeout"
        ? "Tempo limite da requisição excedido."
        : causeMessage || "Falha de rede.",
      { cause },
    );
    this.name = kind === "timeout" ? "TimeoutError" : "NetworkError";
    this.kind = kind;
    this.method = method;
    this.outcomeUncertain = !["GET", "HEAD", "OPTIONS"].includes(method);
  }
}

/** Resposta recebida, mas inutilizável (JSON inválido, arquivo vazio onde se esperava conteúdo). */
export class InvalidResponseError extends Error {
  constructor(message: string, options?: { cause?: unknown }) {
    super(message, options);
    this.name = "InvalidResponseError";
  }
}

/** Falha de transporte (sem resposta HTTP): rede fora, DNS, CORS, conexão recusada. */
export function isNetworkError(error: unknown): boolean {
  if (error instanceof ApiTransportError) return error.kind === "network";
  return (
    error instanceof TypeError &&
    /failed to fetch|networkerror|load failed|network request failed/i.test(
      error.message,
    )
  );
}

/** Requisição que estourou o tempo-limite (`ApiTransportError` ou `AbortSignal.timeout`). */
export function isTimeoutError(error: unknown): boolean {
  return (
    typeof error === "object" &&
    error !== null &&
    (error as { name?: string }).name === "TimeoutError"
  );
}

/**
 * Cancelamento intencional (desmontagem, nova consulta substituindo a anterior, ação do usuário).
 * Não é erro de comunicação nem de timeout: quem captura deve simplesmente ignorar.
 */
export function isAbortError(error: unknown): boolean {
  return (
    typeof error === "object" &&
    error !== null &&
    (error as { name?: string }).name === "AbortError"
  );
}

export function isInvalidResponseError(
  error: unknown,
): error is InvalidResponseError {
  return error instanceof InvalidResponseError;
}

/**
 * `true` quando uma ESCRITA falhou sem resposta (timeout ou rede): o resultado é desconhecido, a
 * operação pode ter sido concluída no servidor.
 */
export function isOutcomeUncertain(error: unknown): boolean {
  return error instanceof ApiTransportError && error.outcomeUncertain;
}
