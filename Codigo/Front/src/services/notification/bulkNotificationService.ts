"use client";

import { API_BASE_URL_WITH_API_PREFIX } from "@/config/api";
import { apiFetch } from "@/services/http/apiClient";
import {
  type Resolution,
  type ResolveOptions,
  resolveItem,
} from "@/services/operation/operationResolution";
import type { OperationItem } from "@/services/operation/operationService";
import { getErrorMessage } from "@/types/common/errorType";
import {
  type ApiError,
  isAbortError,
  isGatewayFailure,
  isOutcomeUncertain,
  readApiError,
} from "@/utils/common/httpError";
import { logError } from "@/utils/common/logger";
import { sanitizeErrorMessage } from "@/utils/common/sanitizeErrorMessage";
import {
  IDEMPOTENCY_HEADER,
  newOperationKey,
} from "@/utils/operation/idempotency";

export interface BulkNotificationRequest {
  files: File[];
  clientIds: number[];
  channels: string[]; // ["email", "whatsapp"]
  destinationType: string; // "clientes" ou "contabilidade"
  customMessage?: string;
  // Campos financeiros para contabilidade
  cardValue?: string;
  cashValue?: string;
  // Destinatários da contabilidade: sem "to", o backend usa os configurados em ACCOUNTING_EMAIL
  to?: string[];
  cc?: string[];
  bcc?: string[];
  individual?: boolean;
}

/**
 * Resultado de UM destinatário. O frontend só afirma o que o backend confirmou:
 * - `sent`: o backend respondeu `success: true`;
 * - `failed`: falha CONFIRMADA (o backend respondeu `success: false` ou um erro de aplicação);
 * - `uncertain`: a requisição saiu, mas o resultado não foi confirmado (timeout, queda de conexão,
 *   corpo perdido, resposta de gateway 502/503/504, cancelamento com a requisição em andamento).
 *   O envio PODE ter acontecido: não é falha, não é sucesso, e não deve ser reenviado às cegas;
 * - `notAttempted`: o lote foi interrompido antes de este destinatário — nada foi enviado.
 */
export type RecipientOutcome = "sent" | "failed" | "uncertain" | "notAttempted";

export interface RecipientResult {
  recipient: string;
  clientId?: number;
  outcome: RecipientOutcome;
  /** Mensagem do backend ou do cliente HTTP, quando houver. */
  message?: string;
  /**
   * Canais que o backend confirmou como entregues, mesmo numa falha parcial (ex.: e-mail OK e
   * WhatsApp com falha). Reenviar duplicaria a mensagem nesses canais.
   */
  deliveredChannels?: string[];
}

export interface BulkNotificationResponse {
  /** `true` quando ao menos um envio foi confirmado (compatibilidade com os consumidores). */
  success: boolean;
  message: string;
  totalSent: number;
  /** Apenas falhas CONFIRMADAS. Resultado incerto NUNCA é somado aqui. */
  totalFailed: number;
  failedRecipients: string[];
  /** Envios sem confirmação: podem ter sido entregues. */
  totalUncertain: number;
  uncertainRecipients: string[];
  /** Destinatários que não chegaram a ser tentados porque o lote foi interrompido. */
  notAttemptedRecipients: string[];
  /** Resultado individual de cada destinatário, na ordem do envio. */
  results: RecipientResult[];
  /** `true` se o lote foi interrompido por cancelamento do chamador. */
  cancelled?: boolean;
  authorizationUrl?: string;
}

export interface BulkSendOptions {
  /**
   * Interrompe o lote DE VERDADE: nenhum destinatário novo é iniciado e a requisição em andamento é
   * abortada no navegador (ex.: tela desmontada). Isso NÃO desfaz o que o servidor já recebeu — o
   * destinatário em andamento fica `uncertain`, e os seguintes `notAttempted`.
   */
  signal?: AbortSignal;
  /**
   * Cancelamento do usuário (botão "Cancelar envio"): NENHUM destinatário novo é iniciado, mas a
   * requisição em andamento NÃO é abortada — o resultado dela é aguardado e contabilizado. O
   * cancelamento no servidor (itens ainda PENDING) é feito antes, por `operationService.cancel`.
   */
  stopSignal?: AbortSignal;
  /** Chave da operação (uma por clique do usuário). Reusada em toda tentativa e consulta. */
  operationKey?: string;
  /** Chamado a cada destinatário concluído (progresso real). */
  onProgress?: (results: RecipientResult[], total: number) => void;
  /** Esperas entre consultas de status enquanto o servidor ainda processa. */
  resolveDelaysMs?: number[];
  sleep?: ResolveOptions["sleep"];
}

/** Referência do destinatário-cliente no backend (a mesma que `operationService.register`). */
export const clientRef = (clientId: number) => `client:${clientId}`;

export function summarize(
  results: RecipientResult[],
  extra: { cancelled?: boolean; authorizationUrl?: string } = {},
): BulkNotificationResponse {
  const of = (outcome: RecipientOutcome) =>
    results.filter((r) => r.outcome === outcome);
  const sent = of("sent").length;
  const failed = of("failed");
  const uncertain = of("uncertain");
  const notAttempted = of("notAttempted");

  let message: string;
  if (sent > 0) {
    const parts = [`${sent} notificação(ões) enviada(s) com sucesso`];
    if (failed.length > 0) parts.push(`${failed.length} falhou(aram)`);
    if (uncertain.length > 0) {
      parts.push(
        `${uncertain.length} sem confirmação de envio (verifique antes de reenviar)`,
      );
    }
    if (notAttempted.length > 0) {
      parts.push(`${notAttempted.length} não enviada(s) (envio interrompido)`);
    }
    message = parts.join(", ");
  } else if (uncertain.length > 0) {
    message =
      "Não foi possível confirmar o envio para " +
      `${uncertain.length} destinatário(s). Pode ter sido enviado: verifique antes de tentar novamente.`;
  } else if (notAttempted.length > 0 && failed.length === 0) {
    message = "Envio interrompido: nenhuma notificação foi enviada.";
  } else {
    message = "Falha ao enviar todas as notificações";
  }

  return {
    success: sent > 0,
    message,
    totalSent: sent,
    totalFailed: failed.length,
    failedRecipients: failed.map((r) => r.recipient),
    totalUncertain: uncertain.length,
    uncertainRecipients: uncertain.map((r) => r.recipient),
    notAttemptedRecipients: notAttempted.map((r) => r.recipient),
    results,
    ...extra,
  };
}

/** `NotificationResponse` do backend: `{ success, message, emailStatus, whatsappStatus }`. */
interface BackendNotificationResponse {
  success?: unknown;
  message?: unknown;
  emailStatus?: unknown;
  whatsappStatus?: unknown;
  operationState?: unknown;
}

function deliveredChannels(body: BackendNotificationResponse): string[] {
  const channels: string[] = [];
  if (body.emailStatus === "OK") channels.push("EMAIL");
  if (body.whatsappStatus === "OK") channels.push("WHATSAPP");
  return channels;
}

function parseAuthorizationUrl(
  message: string | undefined | null,
): string | null {
  if (!message) return null;
  const match = message.match(/(https?:\/\/\S+)/);
  return match ? match[1] : null;
}

interface SendOneInput {
  url: string;
  headers: HeadersInit;
  body: FormData;
  /** Rótulo para a tela ("Cliente ID: 7"). */
  recipient: string;
  /** Referência do item no backend (`client:7`, `accounting`) — é o que o status devolve. */
  ref: string;
  clientId?: number;
  signal?: AbortSignal;
  operationKey: string;
  resolve: ResolveOptions;
}

interface SendOneOutput {
  result: RecipientResult;
  /** URL de reautorização do provedor de e-mail, quando o backend a devolve no erro. */
  authorizationUrl?: string;
  /** Erro HTTP de aplicação (o backend respondeu e recusou). */
  httpError?: ApiError;
  /** O resultado é incerto SÓ porque a resposta se perdeu: o estado do servidor pode resolvê-lo. */
  needsResolution?: boolean;
}

/** Quantas vezes um item que o servidor comprovadamente NÃO processou é reenviado (mesma chave). */
const MAX_SAFE_RESENDS = 2;

/** Uma única requisição de envio, classificada SEM supor nada que o backend não disse. */
async function attemptOnce(input: SendOneInput): Promise<SendOneOutput> {
  const { recipient, clientId } = input;
  const base = { recipient, clientId };
  const lost = (message: string): SendOneOutput => ({
    result: { ...base, outcome: "uncertain", message },
    needsResolution: !input.signal?.aborted,
  });

  // Cancelado antes de sair: nada foi enviado, ao contrário de um cancelamento em andamento.
  if (input.signal?.aborted) {
    return { result: { ...base, outcome: "notAttempted" } };
  }

  let response: Response;
  try {
    const headers = new Headers(input.headers);
    headers.set(IDEMPOTENCY_HEADER, input.operationKey);
    response = await apiFetch(input.url, {
      method: "POST",
      headers,
      body: input.body,
      signal: input.signal,
    });
  } catch (error) {
    if (isOutcomeUncertain(error) || isAbortError(error)) {
      // A requisição pode ter chegado ao servidor mesmo sem resposta (ou depois de cancelada aqui).
      return lost(getErrorMessage(error));
    }
    return {
      result: { ...base, outcome: "failed", message: getErrorMessage(error) },
    };
  }

  if (!response.ok) {
    const errorData = await response
      .clone()
      .json()
      .catch(() => null);
    const httpError = await readApiError(
      response,
      "Erro ao enviar notificações",
    );
    if (isGatewayFailure(httpError)) {
      return lost(
        `O servidor não confirmou o envio (HTTP ${response.status}).`,
      );
    }
    return {
      result: { ...base, outcome: "failed", message: httpError.message },
      authorizationUrl: parseAuthorizationUrl(errorData?.message) ?? undefined,
      httpError,
    };
  }

  // HTTP 200 NÃO basta: o backend responde 200 com `success: false` quando o provedor falha, e com
  // `operationState` quando o estado foi persistido (UNKNOWN = resultado NÃO confirmado).
  let body: BackendNotificationResponse | null;
  try {
    body = (await response.json()) as BackendNotificationResponse | null;
  } catch {
    // Status 200 recebido, mas o corpo se perdeu ou é ilegível: não dá para afirmar nada.
    return lost(
      "O servidor respondeu, mas a confirmação do envio não pôde ser lida.",
    );
  }

  // Texto do backend/provedor exibido ao usuário: descarta stack trace/HTML (vira "sem mensagem").
  const message =
    typeof body?.message === "string"
      ? sanitizeErrorMessage(body.message, "") || undefined
      : undefined;
  const state =
    typeof body?.operationState === "string" ? body.operationState : undefined;

  if (state === "UNKNOWN") {
    // O PRÓPRIO backend registrou que não confirmou o envio: é o estado oficial, sem o que resolver.
    return { result: { ...base, outcome: "uncertain", message } };
  }
  if (state === "PROCESSING") {
    // Outra requisição da mesma operação ainda está enviando: aguardar, nunca reenviar.
    return { ...lost(message ?? "O envio ainda está em processamento.") };
  }
  if (state === "CANCELLED") {
    return { result: { ...base, outcome: "notAttempted", message } };
  }
  if (body?.success === true) {
    return { result: { ...base, outcome: "sent", message } };
  }
  if (body?.success === false) {
    return {
      result: {
        ...base,
        outcome: "failed",
        message,
        deliveredChannels: body ? deliveredChannels(body) : [],
      },
    };
  }
  return lost("Resposta do servidor sem confirmação do envio.");
}

/** Converte o item persistido no servidor no mesmo vocabulário de resultado do envio. */
export function resultFromItem(
  item: OperationItem,
  base: { recipient: string; clientId?: number },
): RecipientResult {
  const message = item.message ?? undefined;
  const detail = item.detail as BackendNotificationResponse | null;
  switch (item.status) {
    case "SUCCEEDED":
      return { ...base, outcome: "sent", message };
    case "FAILED":
      return {
        ...base,
        outcome: "failed",
        message,
        deliveredChannels: detail ? deliveredChannels(detail) : [],
      };
    case "CANCELLED":
      return { ...base, outcome: "notAttempted", message };
    default:
      return { ...base, outcome: "uncertain", message };
  }
}

/**
 * Envia UM destinatário. Se a resposta se perder (timeout, rede, gateway, corpo ilegível), consulta o
 * estado PERSISTIDO no backend com a MESMA chave: se já houver desfecho, ele vale; se o servidor
 * comprovadamente não processou, reenvia com a mesma chave (seguro: no máximo um envio por chave);
 * se não der para verificar, o resultado fica INCERTO e nada é reenviado.
 */
async function sendOne(input: SendOneInput): Promise<SendOneOutput> {
  const base = { recipient: input.recipient, clientId: input.clientId };
  let resends = 0;
  for (;;) {
    const out = await attemptOnce(input);
    if (!out.needsResolution) return out;

    let resolution: Resolution;
    try {
      resolution = await resolveItem(input.operationKey, input.ref, {
        ...input.resolve,
        signal: input.signal,
      });
    } catch {
      return out; // cancelado enquanto verificava: continua incerto
    }

    if (resolution.kind === "settled") {
      return { result: resultFromItem(resolution.item, base) };
    }
    if (resolution.kind === "notStarted" && resends < MAX_SAFE_RESENDS) {
      resends += 1;
      continue;
    }
    return out;
  }
}

export const bulkNotificationService = {
  async sendBulkNotifications(
    request: BulkNotificationRequest,
    options: BulkSendOptions = {},
  ): Promise<BulkNotificationResponse> {
    try {
      const headers: HeadersInit = {};

      if (request.destinationType === "contabilidade") {
        return await this.sendToAccounting(request, headers, options);
      } else if (request.destinationType === "clientes") {
        return await this.sendToClients(request, headers, options);
      }

      throw new Error("Tipo de destinatário inválido");
    } catch (error) {
      logError("Falha ao enviar notificações:", error);
      throw error;
    }
  },

  /**
   * Envia para contabilidade (apenas email)
   */
  async sendToAccounting(
    request: BulkNotificationRequest,
    headers: HeadersInit,
    options: BulkSendOptions = {},
  ): Promise<BulkNotificationResponse> {
    const formData = new FormData();

    request.files.forEach((file) => {
      formData.append("files", file);
    });

    if (request.customMessage) {
      formData.append("customMessage", request.customMessage);
    }

    if (request.cardValue) {
      formData.append("cardValue", request.cardValue);
    }
    if (request.cashValue) {
      formData.append("cashValue", request.cashValue);
    }

    request.to?.forEach((address) => {
      formData.append("to", address);
    });
    request.cc?.forEach((address) => {
      formData.append("cc", address);
    });
    request.bcc?.forEach((address) => {
      formData.append("bcc", address);
    });
    if (request.individual) {
      formData.append("individual", "true");
    }

    // NÃO definir Content-Type - o browser define automaticamente com boundary correto
    const sent = await sendOne({
      url: `${API_BASE_URL_WITH_API_PREFIX}/notifications/accounting/generic-files`,
      headers,
      body: formData,
      recipient: "Contabilidade",
      ref: "accounting",
      signal: options.signal,
      operationKey: options.operationKey ?? newOperationKey(),
      resolve: { delaysMs: options.resolveDelaysMs, sleep: options.sleep },
    });

    if (sent.authorizationUrl) {
      return {
        ...summarize([sent.result]),
        success: false,
        message: "É necessário autorizar o envio de emails novamente.",
        authorizationUrl: sent.authorizationUrl,
      };
    }
    // Recusa de aplicação (400/413/500...): o backend respondeu que NÃO enviou.
    if (sent.httpError) throw sent.httpError;

    const summary = summarize([sent.result]);
    if (sent.result.outcome === "sent") {
      return {
        ...summary,
        message: sent.result.message || "Notificação enviada",
      };
    }
    return summary;
  },

  /**
   * Envia para clientes (email e/ou WhatsApp)
   */
  async sendToClients(
    request: BulkNotificationRequest,
    headers: HeadersInit,
    options: BulkSendOptions = {},
  ): Promise<BulkNotificationResponse> {
    let channel = "EMAIL";
    if (
      request.channels.includes("email") &&
      request.channels.includes("whatsapp")
    ) {
      channel = "BOTH";
    } else if (request.channels.includes("whatsapp")) {
      channel = "WHATSAPP";
    }

    const results: RecipientResult[] = [];
    const label = (clientId: number) => `Cliente ID: ${clientId}`;
    const operationKey = options.operationKey ?? newOperationKey();
    const total = request.clientIds.length;

    for (const clientId of request.clientIds) {
      // Cancelamento do usuário: ninguém novo é iniciado (o servidor já cancelou os PENDING).
      if (options.stopSignal?.aborted) {
        results.push({
          recipient: label(clientId),
          clientId,
          outcome: "notAttempted",
          message: "Envio cancelado antes de este destinatário ser processado.",
        });
        options.onProgress?.([...results], total);
        continue;
      }
      // Lote interrompido (`signal`): `sendOne` devolve `notAttempted` (nada sai).
      const formData = new FormData();
      request.files.forEach((file) => {
        formData.append("files", file);
      });
      formData.append("clientId", clientId.toString());
      formData.append("channel", channel);
      if (request.customMessage) {
        formData.append("customMessage", request.customMessage);
      }

      const sent = await sendOne({
        url: `${API_BASE_URL_WITH_API_PREFIX}/notifications/client/documents`,
        headers,
        body: formData,
        recipient: label(clientId),
        ref: clientRef(clientId),
        clientId,
        signal: options.signal,
        operationKey,
        resolve: { delaysMs: options.resolveDelaysMs, sleep: options.sleep },
      });
      results.push(sent.result);
      options.onProgress?.([...results], total);

      if (sent.authorizationUrl) {
        // Falha de autorização afeta todos os envios igualmente, não faz sentido
        // continuar tentando cliente por cliente.
        return {
          ...summarize(results),
          success: false,
          message: "É necessário autorizar o envio de emails novamente.",
          authorizationUrl: sent.authorizationUrl,
        };
      }
      if (sent.result.outcome !== "sent") {
        logError(
          `Envio para cliente ${clientId}: ${sent.result.outcome}`,
          sent.result.message,
        );
      }
    }

    return summarize(results, {
      cancelled: options.signal?.aborted || options.stopSignal?.aborted,
    });
  },

  /**
   * Lista vazia SÓ quando a consulta deu certo e não há destinatários cadastrados. Qualquer falha
   * (401/403/5xx, rede, corpo inesperado) é lançada, para a tela não tratá-la como "sem cadastro".
   */
  async getAccountingRecipients(): Promise<string[]> {
    const response = await apiFetch(
      `${API_BASE_URL_WITH_API_PREFIX}/notifications/accounting/recipients`,
      {
        method: "GET",
      },
    );

    if (!response.ok) {
      throw await readApiError(
        response,
        "Erro ao buscar destinatários da contabilidade",
      );
    }

    const recipients: unknown = await response.json();
    if (
      !Array.isArray(recipients) ||
      recipients.some((email) => typeof email !== "string")
    ) {
      throw new Error(
        "Resposta inesperada ao buscar destinatários da contabilidade",
      );
    }
    return recipients;
  },
};
