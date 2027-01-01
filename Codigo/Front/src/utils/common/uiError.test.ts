import { describe, expect, it } from "vitest";
import { ApiError, ApiTransportError } from "./httpError";
import { classifyUiError } from "./uiError";

const SEGREDO = "SEGREDO-INTERNO /app/src/x.ts:10 SELECT * FROM users";

describe("classifyUiError", () => {
  it("401 -> sessão; 403 -> permissão; 5xx -> backend", () => {
    expect(classifyUiError(new ApiError("x", 401)).kind).toBe("session");
    expect(classifyUiError(new ApiError("x", 403)).kind).toBe("permission");
    for (const status of [500, 502, 503]) {
      expect(classifyUiError(new ApiError("x", status)).kind).toBe("backend");
    }
  });

  it("rede e timeout -> backend indisponível (distinto de sessão inválida)", () => {
    expect(classifyUiError(new ApiTransportError("network", "GET")).kind).toBe(
      "backend",
    );
    expect(classifyUiError(new ApiTransportError("timeout", "GET")).kind).toBe(
      "backend",
    );
  });

  it("4xx de negócio e erros de renderização -> inesperado", () => {
    expect(classifyUiError(new ApiError("x", 404)).kind).toBe("unexpected");
    expect(
      classifyUiError(new TypeError("Cannot read properties of undefined"))
        .kind,
    ).toBe("unexpected");
    expect(classifyUiError("texto").kind).toBe("unexpected");
    expect(classifyUiError(undefined).kind).toBe("unexpected");
  });

  it("NUNCA expõe a mensagem do erro (stack, SQL, caminhos)", () => {
    for (const error of [
      new Error(SEGREDO),
      new ApiError(SEGREDO, 500),
      new ApiError(SEGREDO, 401),
      new ApiError(SEGREDO, 403),
      new ApiTransportError("network", "GET", new Error(SEGREDO)),
    ]) {
      const view = classifyUiError(error);
      expect(JSON.stringify(view)).not.toMatch(/SEGREDO|SELECT|\/app\/src/);
    }
  });
});
