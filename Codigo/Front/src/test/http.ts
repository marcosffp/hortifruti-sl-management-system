import { vi } from "vitest";

/** Resposta JSON mínima para mocks de `fetch` (não toca a rede). */
export function jsonResponse(body: unknown, status = 200): Response {
  return new Response(body === undefined ? null : JSON.stringify(body), {
    status,
    headers: { "Content-Type": "application/json" },
  });
}

/** Instala um `fetch` falso como global (desfeito automaticamente por `unstubGlobals`). */
export function stubFetch(
  impl: (...args: Parameters<typeof fetch>) => unknown,
) {
  const mock = vi.fn(impl as typeof fetch);
  vi.stubGlobal("fetch", mock);
  return mock;
}

/** URL (string) da n-ésima chamada de um mock de fetch. */
export function callUrl(mock: ReturnType<typeof vi.fn>, index: number): string {
  return String(mock.mock.calls[index][0]);
}

/** Chamadas de ENVIO (POST em /notifications), excluindo registro/consulta/cancelamento de /operations. */
export function sendCalls(mock: ReturnType<typeof vi.fn>) {
  return mock.mock.calls.filter(
    ([url]) => !String(url).includes("/operations"),
  );
}

/** Chamada de consulta/registro de operação (não é envio). */
export function isOperationsCall(url: unknown): boolean {
  return String(url).includes("/operations");
}

/** Resposta de 404 do backend para uma operação desconhecida (a requisição original nunca chegou). */
export const operationNotFound = () =>
  jsonResponse({ message: "Operação não encontrada" }, 404);

/**
 * `fetch` falso para telas/hooks de envio: as chamadas de `/operations` (registro, consulta,
 * cancelamento) são respondidas à parte e NÃO chegam ao `send`, que trata só o envio em si.
 * Registro e cancelamento dão certo; a consulta de status indica servidor inalcançável (resultado
 * não verificável), como num timeout real.
 */
export function stubSendFetch(
  send: (...args: Parameters<typeof fetch>) => unknown,
) {
  return stubFetch(async (url, init) => {
    if (isOperationsCall(url)) {
      return String(url).endsWith("/operations") ||
        String(url).endsWith("/cancel")
        ? jsonResponse({ operationId: "op", items: [] })
        : jsonResponse({ message: "indisponível" }, 500);
    }
    return send(url, init);
  });
}
