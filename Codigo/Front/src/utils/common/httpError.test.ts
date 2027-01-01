import { describe, expect, it } from "vitest";
import { getErrorMessage } from "@/types/common/errorType";
import {
  ApiError,
  ApiTransportError,
  InvalidResponseError,
  isAbortError,
  isApiError,
  isInvalidResponseError,
  isNetworkError,
  isOutcomeUncertain,
  isTimeoutError,
  pickBackendMessage,
  readApiError,
  readErrorMessage,
} from "./httpError";

function resp(body: unknown, status: number, raw = false): Response {
  return new Response(raw ? (body as string) : JSON.stringify(body), {
    status,
    headers: { "Content-Type": raw ? "text/html" : "application/json" },
  });
}

describe("readApiError — corpo de erro do backend", () => {
  it.each([
    [400, "Erro de validação", "Senha é obrigatória"],
    [
      401,
      "Não Autenticado",
      "Autenticação necessária. Faça login para continuar.",
    ],
    [403, "Acesso Negado", "Você não tem permissão para acessar este recurso."],
    [404, "Recurso não encontrado", "O recurso solicitado não existe."],
    [409, "Conflito", "Registro já existe."],
    [422, "Importação Cielo recusada", "Arquivo com erros."],
    [500, "Erro interno", "Erro inesperado. Tente novamente."],
  ])("%i preserva status e usa `message` (e não o título `error`)", async (status, error, message) => {
    const err = await readApiError(
      resp({ error, message, requestId: "rq-1" }, status),
      "Falha",
    );

    expect(err).toBeInstanceOf(ApiError);
    expect(err.status).toBe(status);
    expect(err.message).toBe(message);
    expect(err.fromBackend).toBe(true);
    expect(err.requestId).toBe("rq-1");
  });

  it("aceita os campos legados `mensagem` e `erro`", async () => {
    expect(
      (await readApiError(resp({ mensagem: "Legado A" }, 409), "x")).message,
    ).toBe("Legado A");
    expect(
      (await readApiError(resp({ erro: "Legado B" }, 401), "x")).message,
    ).toBe("Legado B");
  });

  it("`message` tem prioridade sobre `mensagem` e `erro`", async () => {
    const err = await readApiError(
      resp({ message: "novo", mensagem: "velho", erro: "mais velho" }, 400),
      "x",
    );
    expect(err.message).toBe("novo");
  });

  it("expõe o código PASSWORD_CHANGE_REQUIRED", async () => {
    const err = await readApiError(
      resp(
        {
          error: "Troca de senha obrigatória",
          message: "Troque sua senha temporária antes de continuar.",
          code: "PASSWORD_CHANGE_REQUIRED",
          erro: "PASSWORD_CHANGE_REQUIRED",
        },
        403,
      ),
      "x",
    );
    expect(err.status).toBe(403);
    expect(err.code).toBe("PASSWORD_CHANGE_REQUIRED");
    expect(err.message).toBe("Troque sua senha temporária antes de continuar.");
  });

  it("expõe retryAfter numérico e ignora não numérico", async () => {
    expect(
      (await readApiError(resp({ message: "m", retryAfter: 30 }, 429), "x"))
        .retryAfter,
    ).toBe(30);
    expect(
      (await readApiError(resp({ message: "m", retryAfter: "30" }, 429), "x"))
        .retryAfter,
    ).toBeUndefined();
  });

  it("sem mensagem útil usa o fallback COM o status HTTP", async () => {
    const err = await readApiError(
      resp({ error: "Só o título" }, 502),
      "Erro ao salvar",
    );
    expect(err.message).toBe("Erro ao salvar (HTTP 502)");
    expect(err.fromBackend).toBe(false);
    expect(err.status).toBe(502);
  });

  it("resposta sem corpo (204/vazia) usa o fallback", async () => {
    const err = await readApiError(
      new Response(null, { status: 500 }),
      "Erro ao salvar",
    );
    expect(err.message).toBe("Erro ao salvar (HTTP 500)");
  });

  it("corpo que não é JSON (HTML de proxy) usa o fallback", async () => {
    const err = await readApiError(
      resp("<html>502 Bad Gateway</html>", 502, true),
      "Erro ao salvar",
    );
    expect(err.message).toBe("Erro ao salvar (HTTP 502)");
  });

  it("mensagem de negócio longa (até 600 caracteres) chega inteira; acima disso, fallback", async () => {
    const longa = "Boleto em desfecho incerto; não emita novamente. "
      .repeat(10)
      .trim();
    expect(
      (await readApiError(resp({ message: longa }, 400), "Erro")).message,
    ).toBe(longa);

    const enorme = "y".repeat(601);
    expect(
      (await readApiError(resp({ message: enorme }, 400), "Erro")).message,
    ).toBe("Erro (HTTP 400)");
  });

  it("não exibe stack trace nem HTML vindos no campo message", async () => {
    const trace = await readApiError(
      resp(
        {
          message: "java.lang.NullPointerException at com.foo.Bar(Bar.java:1)",
        },
        500,
      ),
      "Erro",
    );
    expect(trace.message).toBe("Erro (HTTP 500)");
    const html = await readApiError(
      resp({ message: "<h1>Erro</h1>" }, 500),
      "Erro",
    );
    expect(html.message).toBe("Erro (HTTP 500)");
  });

  it("JSON que não é objeto (array/string/null) usa o fallback", async () => {
    for (const body of [["a"], "texto", null]) {
      const err = await readApiError(resp(body, 400), "Erro");
      expect(err.message).toBe("Erro (HTTP 400)");
    }
  });

  it("não consome o corpo da resposta original", async () => {
    const response = resp({ message: "Falhou" }, 400);
    await readApiError(response, "x");
    expect(await response.json()).toEqual({ message: "Falhou" });
  });

  it("corpo já consumido não derruba: devolve o fallback", async () => {
    const response = resp({ message: "Falhou" }, 400);
    await response.text();
    const err = await readApiError(response, "Erro");
    expect(err.message).toBe("Erro (HTTP 400)");
  });
});

describe("readErrorMessage / pickBackendMessage", () => {
  it("devolve só o texto: backend ou fallback exato", async () => {
    expect(
      await readErrorMessage(resp({ message: "Do backend" }, 400), "Fallback."),
    ).toBe("Do backend");
    expect(await readErrorMessage(resp({}, 400), "Fallback.")).toBe(
      "Fallback.",
    );
  });

  it("ignora mensagens em branco", () => {
    expect(pickBackendMessage({ message: "   ", mensagem: "ok" })).toBe("ok");
    expect(pickBackendMessage(null)).toBeNull();
  });
});

describe("falhas sem resposta HTTP", () => {
  it("reconhece falha de rede de cada navegador", () => {
    for (const message of [
      "Failed to fetch",
      "NetworkError when attempting to fetch resource.",
      "Load failed",
    ]) {
      expect(isNetworkError(new TypeError(message))).toBe(true);
    }
    expect(isNetworkError(new TypeError("x is not a function"))).toBe(false);
    expect(isNetworkError(new Error("Failed to fetch"))).toBe(false);
  });

  it("reconhece timeout", () => {
    expect(isTimeoutError(new DOMException("tempo", "TimeoutError"))).toBe(
      true,
    );
    expect(isTimeoutError(new DOMException("cancelado", "AbortError"))).toBe(
      false,
    );
    expect(isTimeoutError(null)).toBe(false);
  });

  it("isApiError distingue ApiError de erros comuns", () => {
    expect(isApiError(new ApiError("x", 400))).toBe(true);
    expect(isApiError(new Error("x"))).toBe(false);
  });
});

describe("getErrorMessage — o que o usuário vê", () => {
  it("falha de rede NÃO vira erro do servidor nem sessão expirada", () => {
    const text = getErrorMessage(new TypeError("Failed to fetch"));
    expect(text).toMatch(/conectar ao servidor/i);
    expect(text).not.toMatch(/sessão|expirou|login/i);
  });

  it("timeout tem mensagem própria", () => {
    expect(getErrorMessage(new DOMException("t", "TimeoutError"))).toMatch(
      /demorou demais/i,
    );
  });

  it("ApiError mostra a mensagem do backend", () => {
    expect(
      getErrorMessage(
        new ApiError("Este nome já está sendo usado por outro usuário", 400),
      ),
    ).toBe("Este nome já está sendo usado por outro usuário");
  });

  it("valor desconhecido", () => {
    expect(getErrorMessage(undefined)).toBe("Erro desconhecido");
  });
});

describe("readApiError — opção plainText (erro em texto puro)", () => {
  const text = (body: string, status = 409) =>
    new Response(body, { status, headers: { "Content-Type": "text/plain" } });

  it("sem a opção, texto puro NÃO vira mensagem (comportamento padrão preservado)", async () => {
    const err = await readApiError(text("Boleto já baixado"), "Falha");
    expect(err.message).toBe("Falha (HTTP 409)");
    expect(err.fromBackend).toBe(false);
  });

  it("com plainText, usa o texto do backend", async () => {
    const err = await readApiError(text("Boleto já baixado"), "Falha", {
      plainText: true,
    });
    expect(err.message).toBe("Boleto já baixado");
    expect(err.status).toBe(409);
    expect(err.fromBackend).toBe(true);
  });

  it("com plainText, JSON continua tendo prioridade sobre o texto bruto", async () => {
    const err = await readApiError(resp({ message: "do JSON" }, 400), "Falha", {
      plainText: true,
    });
    expect(err.message).toBe("do JSON");
  });

  it("com plainText, HTML/stack trace continua sendo descartado", async () => {
    const html = await readApiError(
      text("<html><body>Bad Gateway</body></html>", 502),
      "Falha",
      { plainText: true },
    );
    expect(html.message).toBe("Falha (HTTP 502)");

    const stack = await readApiError(
      text(
        "java.lang.IllegalStateException: x\n\tat com.foo.Bar(Bar.java:1)",
        500,
      ),
      "Falha",
      { plainText: true },
    );
    expect(stack.message).toBe("Falha (HTTP 500)");
  });

  it("não consome o corpo da resposta original", async () => {
    const response = text("Boleto já baixado");
    await readApiError(response, "Falha", { plainText: true });
    expect(await response.text()).toBe("Boleto já baixado");
  });
});

describe("classificação das falhas sem resposta", () => {
  it("ApiTransportError: rede, timeout, cancelamento e resposta inválida são categorias distintas", () => {
    const network = new ApiTransportError(
      "network",
      "GET",
      new TypeError("Failed to fetch"),
    );
    const timeout = new ApiTransportError("timeout", "GET");
    const abort = new DOMException("cancelada", "AbortError");
    const invalid = new InvalidResponseError("JSON inválido");

    expect(isNetworkError(network)).toBe(true);
    expect(isTimeoutError(network)).toBe(false);

    expect(isTimeoutError(timeout)).toBe(true);
    expect(isNetworkError(timeout)).toBe(false);

    expect(isAbortError(abort)).toBe(true);
    expect(isNetworkError(abort)).toBe(false);
    expect(isTimeoutError(abort)).toBe(false);

    expect(isInvalidResponseError(invalid)).toBe(true);
    expect(isNetworkError(invalid)).toBe(false);
    expect(isApiError(invalid)).toBe(false);
  });

  it("TypeError cru do fetch continua reconhecido como rede (compatibilidade)", () => {
    expect(isNetworkError(new TypeError("Failed to fetch"))).toBe(true);
    expect(isNetworkError(new TypeError("outra coisa"))).toBe(false);
  });

  it("resultado incerto: só falha SEM resposta de ESCRITA", () => {
    for (const method of ["POST", "PUT", "PATCH", "DELETE"]) {
      expect(isOutcomeUncertain(new ApiTransportError("timeout", method))).toBe(
        true,
      );
      expect(isOutcomeUncertain(new ApiTransportError("network", method))).toBe(
        true,
      );
    }
    for (const method of ["GET", "HEAD"]) {
      expect(isOutcomeUncertain(new ApiTransportError("timeout", method))).toBe(
        false,
      );
    }
    expect(isOutcomeUncertain(new ApiError("HTTP 500", 500))).toBe(false);
    expect(isOutcomeUncertain(new Error("x"))).toBe(false);
  });
});

describe("getErrorMessage — mensagens ao usuário", () => {
  it("escrita sem resposta: pede verificação, jamais sugere repetir", () => {
    const message = getErrorMessage(new ApiTransportError("timeout", "POST"));
    expect(message).toMatch(/confirmar se a opera/i);
    expect(message).toMatch(/verifique/i);
    expect(message).not.toMatch(/tente novamente/i);
  });

  it("leitura sem resposta mantém as mensagens de conexão/tempo", () => {
    expect(
      getErrorMessage(
        new ApiTransportError(
          "network",
          "GET",
          new TypeError("Failed to fetch"),
        ),
      ),
    ).toMatch(/conectar ao servidor/i);
    expect(getErrorMessage(new ApiTransportError("timeout", "GET"))).toMatch(
      /demorou demais/i,
    );
  });

  it("cancelamento intencional não é apresentado como falha de comunicação", () => {
    const message = getErrorMessage(new DOMException("x", "AbortError"));
    expect(message).not.toMatch(/conectar|servidor|demorou/i);
  });

  it("resposta inválida mostra a explicação, não 'erro desconhecido'", () => {
    expect(
      getErrorMessage(
        new InvalidResponseError("Resposta inválida do servidor."),
      ),
    ).toBe("Resposta inválida do servidor.");
  });

  it("erro HTTP mantém a mensagem do backend", () => {
    expect(
      getErrorMessage(
        new ApiError("Número já usado", 422, { fromBackend: true }),
      ),
    ).toBe("Número já usado");
  });
});
