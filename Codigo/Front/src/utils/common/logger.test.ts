import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { ApiError, ApiTransportError } from "./httpError";
import { describeError, logError, logWarn, redactSensitive } from "./logger";

const CANARIES = {
  jwt: "eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiJjYW5hcmlvIn0.assinaturaCanario123",
  senha: "SenhaCanario#789",
  chave: "AIzaCanarioDaChave000",
  cpf: "123.456.789-09",
  cnpj: "12.345.678/0001-95",
  email: "cliente.canario@exemplo.invalid",
  nfe: "31260412345678000195550010000012341000012345",
};

let logged: unknown[][];
beforeEach(() => {
  logged = [];
  vi.spyOn(console, "error").mockImplementation((...a) => {
    logged.push(a);
  });
  vi.spyOn(console, "warn").mockImplementation((...a) => {
    logged.push(a);
  });
});
afterEach(() => vi.restoreAllMocks());

const output = () => JSON.stringify(logged);

describe("redactSensitive", () => {
  it.each([
    ["JWT", CANARIES.jwt],
    ["header Bearer", `Authorization: Bearer ${CANARIES.jwt}`],
    ["senha em chave=valor", `senha=${CANARIES.senha}`],
    ["senha em JSON", `{"password": "${CANARIES.senha}"}`],
    [
      "chave de API em URL",
      `https://x.invalid/a?input=1&key=${CANARIES.chave}`,
    ],
    ["cookie", `auth_token=${CANARIES.jwt}; Path=/`],
    ["CPF", `cliente ${CANARIES.cpf}`],
    ["CNPJ", `empresa ${CANARIES.cnpj}`],
    ["e-mail", `contato ${CANARIES.email}`],
    ["chave de NF-e", `NF ${CANARIES.nfe}`],
    ["credenciais na URL", `https://usuario:${CANARIES.senha}@host.invalid/x`],
  ])("mascara %s", (_name, text) => {
    const result = redactSensitive(text);
    for (const secret of Object.values(CANARIES)) {
      expect(result).not.toContain(secret);
    }
  });

  it("preserva texto comum", () => {
    expect(redactSensitive("Falha ao carregar clientes (HTTP 500)")).toBe(
      "Falha ao carregar clientes (HTTP 500)",
    );
  });
});

describe("logError / logWarn", () => {
  it("nunca imprime stack, cause nem o objeto do erro", () => {
    const error = new Error(`falhou com senha=${CANARIES.senha}`, {
      cause: { token: CANARIES.jwt, cpf: CANARIES.cpf },
    });
    error.stack = `Error: x\n    at segredo (/app/${CANARIES.chave}.js:1:1)`;

    logError("Falha ao salvar:", error);

    expect(logged).toHaveLength(1);
    expect(logged[0]).toHaveLength(1); // uma única string, nunca o objeto
    expect(typeof logged[0][0]).toBe("string");
    expect(output()).not.toContain("    at ");
    for (const secret of Object.values(CANARIES)) {
      expect(output()).not.toContain(secret);
    }
  });

  it("ApiError: status, código e requestId (para casar com o log do backend) são preservados", () => {
    const error = new ApiError("Cliente não encontrado", 404, {
      code: "CLIENT_NOT_FOUND",
      requestId: "req-123",
    });
    logError("Falha:", error);
    expect(output()).toContain("status=404");
    expect(output()).toContain("code=CLIENT_NOT_FOUND");
    expect(output()).toContain("requestId=req-123");
    expect(output()).toContain("Cliente não encontrado");
  });

  it("ApiTransportError: tipo da falha, sem a causa de baixo nível", () => {
    const error = new ApiTransportError(
      "network",
      "POST",
      new TypeError(`Failed to fetch ${CANARIES.jwt}`),
    );
    logError("Falha:", error);
    expect(output()).toContain("kind=network");
    expect(output()).not.toContain(CANARIES.jwt);
  });

  it("não repete a requisição nem silencia: sempre registra", () => {
    logError("Algo falhou:", new Error("x"));
    logWarn("Aviso:", "texto");
    expect(logged).toHaveLength(2);
  });

  it("trunca mensagens longas", () => {
    expect(describeError(new Error("a".repeat(5000))).length).toBeLessThan(400);
  });

  it("valores que não são Error não vazam o conteúdo", () => {
    logError("Falha:", { token: CANARIES.jwt, senha: CANARIES.senha });
    expect(output()).not.toContain(CANARIES.jwt);
    expect(output()).not.toContain(CANARIES.senha);
    expect(describeError(undefined)).toBe("sem detalhe");
    expect(describeError(null)).toBe("sem detalhe");
  });

  it("sem erro: só o contexto", () => {
    logError("Somente contexto");
    expect(logged[0]).toEqual(["Somente contexto"]);
  });
});
