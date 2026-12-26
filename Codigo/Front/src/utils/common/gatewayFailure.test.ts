/**
 * Falha do CAMINHO até o backend x recusa da aplicação. O proxy do Next responde `500 Internal Server
 * Error` em texto puro quando a conexão com o backend cai no meio da resposta: a operação pode ter
 * sido concluída, então não é falha confirmada.
 */
import { describe, expect, it } from "vitest";
import { isGatewayFailure, readApiError } from "./httpError";

const plain500 = () =>
  new Response("Internal Server Error", {
    status: 500,
    headers: { "Content-Type": "text/plain" },
  });
const json = (status: number, body: unknown) =>
  new Response(JSON.stringify(body), {
    status,
    headers: { "Content-Type": "application/json" },
  });

describe("isGatewayFailure", () => {
  it.each([408, 502, 503, 504])("HTTP %i: falha de gateway", async (status) => {
    const error = await readApiError(new Response("x", { status }), "falha");
    expect(isGatewayFailure(error)).toBe(true);
  });

  it("500 em texto puro (proxy do Next, conexão perdida): falha de gateway", async () => {
    const error = await readApiError(plain500(), "falha");
    expect(isGatewayFailure(error)).toBe(true);
  });

  it("500 com JSON do backend: recusa da aplicação, NÃO é gateway", async () => {
    const error = await readApiError(
      json(500, { message: "Erro interno ao processar" }),
      "falha",
    );
    expect(isGatewayFailure(error)).toBe(false);
  });

  it.each([
    400, 401, 403, 404, 409, 422,
  ])("HTTP %i sem corpo: erro de cliente, nunca gateway", async (status) => {
    const error = await readApiError(new Response("", { status }), "falha");
    expect(isGatewayFailure(error)).toBe(false);
  });
});
