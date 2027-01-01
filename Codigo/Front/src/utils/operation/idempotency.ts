/**
 * Chave de idempotência de uma operação (envio de notificações, importação de extratos).
 *
 * A chave é gerada UMA vez, quando o usuário inicia a operação, e reutilizada em toda tentativa e
 * consulta dela (timeout, nova tentativa segura, verificação de status). Gerar outra chave a cada
 * tentativa anularia a proteção: o backend a trataria como uma operação nova e enviaria de novo.
 */
export const IDEMPOTENCY_HEADER = "Idempotency-Key";

export function newOperationKey(): string {
  if (
    typeof crypto !== "undefined" &&
    typeof crypto.randomUUID === "function"
  ) {
    return crypto.randomUUID();
  }
  // Fallback (navegadores sem randomUUID): 128 bits aleatórios em hexadecimal.
  const bytes = new Uint8Array(16);
  crypto.getRandomValues(bytes);
  return Array.from(bytes, (b) => b.toString(16).padStart(2, "0")).join("");
}
