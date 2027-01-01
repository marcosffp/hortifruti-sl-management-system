/**
 * Log de erros do frontend (navegador e Server Actions).
 *
 * Por que existe: `console.error(error)` imprime o objeto inteiro — stack, `cause` e tudo o que o
 * erro carregar (corpo de resposta, URL com chave, dados de cliente). Aqui só sai um resumo
 * seguro: tipo do erro, status HTTP, código, `requestId` (para casar com o log do backend) e a
 * mensagem, truncada e com dados sensíveis mascarados. Nunca stack nem `cause`.
 *
 * O destino continua sendo o console (não há serviço de log remoto no projeto). Não silencia erros:
 * toda falha diagnosticável continua registrada.
 */

const MAX_LENGTH = 300;

const REDACTIONS: Array<[RegExp, string]> = [
  // Credenciais em URL (https://usuario:senha@host).
  [/(https?:\/\/)[^\s/@:]+:[^\s/@]+@/gi, "$1[redigido]@"],
  // JWT e cabeçalhos Bearer.
  [/\beyJ[\w-]{8,}\.[\w-]{8,}\.[\w-]*/g, "[jwt]"],
  [/\bBearer\s+[\w.~+/=-]+/gi, "Bearer [redigido]"],
  // chave=valor / "chave": "valor" para nomes de segredo.
  [
    /((?:api[_-]?key|key|token|secret|senha|password|passwd|pwd|authorization|cookie|auth_token|refresh_token)["'\s]*[:=]["'\s]*)[^\s&"',;]+/gi,
    "$1[redigido]",
  ],
  // Chave de NF-e (44 dígitos), linha digitável de boleto etc.
  [/\b\d{20,}\b/g, "[numero-longo]"],
  [/\b\d{2}\.?\d{3}\.?\d{3}\/?\d{4}-?\d{2}\b/g, "[cnpj]"],
  [/\b\d{3}\.?\d{3}\.?\d{3}-?\d{2}\b/g, "[cpf]"],
  [/[\w.+-]+@[\w-]+(?:\.[\w-]+)+/g, "[email]"],
];

/** Mascara credenciais, tokens, CPF/CNPJ, e-mails e números longos de um texto. */
export function redactSensitive(text: string): string {
  return REDACTIONS.reduce(
    (current, [pattern, replacement]) => current.replace(pattern, replacement),
    text,
  );
}

function field(error: object, name: string): string | undefined {
  const value = (error as Record<string, unknown>)[name];
  return typeof value === "string" || typeof value === "number"
    ? `${name}=${redactSensitive(String(value))}`
    : undefined;
}

/** Resumo seguro de um erro: sem stack, sem `cause`, mensagem truncada e mascarada. */
export function describeError(error: unknown): string {
  if (error === null || error === undefined) return "sem detalhe";
  if (typeof error === "string") {
    return redactSensitive(error).slice(0, MAX_LENGTH);
  }
  if (error instanceof Error) {
    const details = ["status", "code", "kind", "requestId"]
      .map((name) => field(error, name))
      .filter(Boolean)
      .join(" ");
    const message = redactSensitive(error.message).slice(0, MAX_LENGTH);
    return `${error.name}: ${message}${details ? ` [${details}]` : ""}`;
  }
  return `valor do tipo ${typeof error}`;
}

/** `console.error` com resumo seguro. `context` descreve a operação, sem dados de pessoas. */
export function logError(context: string, error?: unknown): void {
  console.error(
    error === undefined ? context : `${context} ${describeError(error)}`,
  );
}

/** `console.warn` com resumo seguro. */
export function logWarn(context: string, error?: unknown): void {
  console.warn(
    error === undefined ? context : `${context} ${describeError(error)}`,
  );
}
