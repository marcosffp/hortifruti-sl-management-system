import { beforeEach, describe, expect, it, vi } from "vitest";
import { jsonResponse } from "@/test/http";
import type { ApiError } from "@/utils/common/httpError";

const user = {
  id: 1,
  username: "gestor",
  name: "Gestor",
  roles: ["MANAGER"],
  environment: "LOCAL",
};

let baseFetch: ReturnType<typeof vi.fn>;
let locationStub: { href: string; pathname: string };

/** Responde por URL; cada entrada pode ser uma lista de respostas consumidas em ordem. */
function route(
  table: Record<string, Array<Response | Error | (() => Response)>>,
) {
  const queues = new Map(Object.entries(table).map(([k, v]) => [k, [...v]]));
  baseFetch.mockImplementation(
    async (input: RequestInfo | URL, init?: RequestInit) => {
      const url = String(input);
      const key = `${(init?.method ?? "GET").toUpperCase()} ${url}`;
      const queue = queues.get(key);
      if (!queue || queue.length === 0) {
        throw new Error(`Chamada inesperada no teste: ${key}`);
      }
      const next = queue.length > 1 ? queue.shift() : queue[0];
      if (next instanceof Error) throw next;
      return typeof next === "function" ? next() : next?.clone();
    },
  );
}

function callsTo(method: string, url: string) {
  return baseFetch.mock.calls.filter(
    ([input, init]) =>
      String(input) === url &&
      ((init as RequestInit | undefined)?.method ?? "GET") === method,
  ).length;
}

let apiFetch: typeof import("./apiClient").apiFetch;

async function installFresh() {
  // O cliente guarda estado em variáveis de módulo (redirecting) e o authService mantém
  // requisições pendentes; módulos novos por teste evitam contaminação entre casos.
  vi.resetModules();
  ({ apiFetch } = await import("./apiClient"));
}

beforeEach(() => {
  baseFetch = vi.fn();
  vi.stubGlobal("fetch", baseFetch);
  locationStub = { href: "http://localhost/dashboard", pathname: "/dashboard" };
  vi.stubGlobal("location", locationStub);
});

describe("respostas que não exigem refresh", () => {
  it("devolve respostas 2xx sem tocar em /auth/refresh", async () => {
    route({ "GET /api/clients": [jsonResponse([{ id: 1 }])] });
    await installFresh();

    const response = await apiFetch("/api/clients");

    expect(response.status).toBe(200);
    expect(callsTo("POST", "/api/auth/refresh")).toBe(0);
  });

  it.each([400, 403, 404, 500])("%i não dispara refresh", async (status) => {
    route({ "GET /api/clients": [jsonResponse({}, status)] });
    await installFresh();

    const response = await apiFetch("/api/clients");

    expect(response.status).toBe(status);
    expect(callsTo("POST", "/api/auth/refresh")).toBe(0);
    expect(callsTo("GET", "/api/clients")).toBe(1);
  });

  it("401 em URL fora da API não dispara refresh", async () => {
    route({
      "GET https://viacep.com.br/ws/30130010/json/": [jsonResponse({}, 401)],
    });
    await installFresh();

    const response = await apiFetch("https://viacep.com.br/ws/30130010/json/");

    expect(response.status).toBe(401);
    expect(callsTo("POST", "/api/auth/refresh")).toBe(0);
  });

  it.each([
    "/api/auth",
    "/api/auth/me",
    "/api/auth/refresh",
    "/api/auth/logout",
  ])("401 em %s (rota de autenticação) não tenta refresh", async (path) => {
    route({ [`POST ${path}`]: [jsonResponse({}, 401)] });
    await installFresh();

    const response = await apiFetch(path, { method: "POST" });

    expect(response.status).toBe(401);
    expect(callsTo("POST", "/api/auth/refresh")).toBe(
      path === "/api/auth/refresh" ? 1 : 0,
    );
  });
});

describe("401 com refresh", () => {
  it("renova a sessão e repete a requisição original uma vez", async () => {
    route({
      "GET /api/clients": [jsonResponse({}, 401), jsonResponse([{ id: 1 }])],
      "POST /api/auth/refresh": [jsonResponse(user)],
    });
    await installFresh();

    const response = await apiFetch("/api/clients");

    expect(response.status).toBe(200);
    expect(await response.json()).toEqual([{ id: 1 }]);
    expect(callsTo("POST", "/api/auth/refresh")).toBe(1);
    expect(callsTo("GET", "/api/clients")).toBe(2);
    expect(locationStub.href).toBe("http://localhost/dashboard");
  });

  it("não repete em laço: se a repetição também der 401, devolve o 401", async () => {
    route({
      "GET /api/clients": [jsonResponse({}, 401)],
      "POST /api/auth/refresh": [jsonResponse(user)],
    });
    await installFresh();

    const response = await apiFetch("/api/clients");

    expect(response.status).toBe(401);
    expect(callsTo("GET", "/api/clients")).toBe(2);
    expect(callsTo("POST", "/api/auth/refresh")).toBe(1);
  });

  it("repete também requisições de escrita após refresh bem-sucedido (a requisição original não chegou a ser aceita)", async () => {
    route({
      "POST /api/purchases/manual": [
        jsonResponse({}, 401),
        jsonResponse({ id: 9 }, 201),
      ],
      "POST /api/auth/refresh": [jsonResponse(user)],
    });
    await installFresh();

    const response = await apiFetch("/api/purchases/manual", {
      method: "POST",
      body: JSON.stringify({ a: 1 }),
    });

    expect(response.status).toBe(201);
    expect(callsTo("POST", "/api/purchases/manual")).toBe(2);
  });

  it("refresh recusado (unauthenticated) redireciona para /login e devolve o 401 original", async () => {
    route({
      "GET /api/clients": [jsonResponse({}, 401)],
      "POST /api/auth/refresh": [jsonResponse({}, 401)],
    });
    await installFresh();

    const response = await apiFetch("/api/clients");

    expect(response.status).toBe(401);
    expect(callsTo("GET", "/api/clients")).toBe(1);
    expect(locationStub.href).toBe("/login");
  });

  it("não redireciona de novo quando já está em /login", async () => {
    locationStub.pathname = "/login";
    locationStub.href = "http://localhost/login";
    route({
      "GET /api/clients": [jsonResponse({}, 401)],
      "POST /api/auth/refresh": [jsonResponse({}, 401)],
    });
    await installFresh();

    await apiFetch("/api/clients");

    expect(locationStub.href).toBe("http://localhost/login");
  });

  it("redireciona só uma vez mesmo com várias requisições falhando juntas", async () => {
    route({
      "GET /api/a": [jsonResponse({}, 401)],
      "GET /api/b": [jsonResponse({}, 401)],
      "POST /api/auth/refresh": [jsonResponse({}, 401)],
    });
    await installFresh();
    const hrefSetter = vi.fn();
    let href = locationStub.href;
    Object.defineProperty(locationStub, "href", {
      get: () => href,
      set: (value: string) => {
        hrefSetter(value);
        href = value;
        locationStub.pathname = "/dashboard";
      },
      configurable: true,
    });

    await Promise.all([apiFetch("/api/a"), apiFetch("/api/b")]);

    expect(hrefSetter).toHaveBeenCalledTimes(1);
    expect(hrefSetter).toHaveBeenCalledWith("/login");
  });

  it("backend indisponível durante o refresh NÃO desloga: devolve o 401 sem redirecionar", async () => {
    route({
      "GET /api/clients": [jsonResponse({}, 401)],
      "POST /api/auth/refresh": [jsonResponse({}, 503)],
    });
    await installFresh();

    const response = await apiFetch("/api/clients");

    expect(response.status).toBe(401);
    expect(locationStub.href).toBe("http://localhost/dashboard");
    expect(callsTo("GET", "/api/clients")).toBe(1);
  });

  it("erro de rede durante o refresh também não desloga", async () => {
    route({
      "GET /api/clients": [jsonResponse({}, 401)],
      "POST /api/auth/refresh": [new TypeError("Failed to fetch")],
    });
    await installFresh();

    const response = await apiFetch("/api/clients");

    expect(response.status).toBe(401);
    expect(locationStub.href).toBe("http://localhost/dashboard");
  });

  it("requisições concorrentes com 401 compartilham um único refresh", async () => {
    route({
      "GET /api/a": [jsonResponse({}, 401), jsonResponse({ ok: "a" })],
      "GET /api/b": [jsonResponse({}, 401), jsonResponse({ ok: "b" })],
      "POST /api/auth/refresh": [jsonResponse(user)],
    });
    await installFresh();

    const [a, b] = await Promise.all([apiFetch("/api/a"), apiFetch("/api/b")]);

    expect(a.status).toBe(200);
    expect(b.status).toBe(200);
    expect(callsTo("POST", "/api/auth/refresh")).toBe(1);
  });

  it("URL absoluta que não começa com o prefixo da API não é tratada como API (sem refresh)", async () => {
    route({ "GET http://localhost/api/clients": [jsonResponse({}, 401)] });
    await installFresh();

    const response = await apiFetch("http://localhost/api/clients");

    expect(response.status).toBe(401);
    expect(callsTo("POST", "/api/auth/refresh")).toBe(0);
  });

  it("dois pedidos em voo recebem 401 em momentos diferentes: um único refresh (sem rotacionar o token de novo)", async () => {
    // Saldo do header e do dashboard: os dois saem com o cookie antigo; o 401 do segundo só chega
    // depois que o refresh do primeiro já terminou (o `pending` do authService já foi limpo).
    const answer401 = new Map<string, () => void>();
    baseFetch.mockImplementation(
      async (input: RequestInfo | URL, init?: RequestInit) => {
        const url = String(input);
        const method = (init?.method ?? "GET").toUpperCase();
        if (method === "POST" && url === "/api/auth/refresh") {
          return jsonResponse(user);
        }
        if (url !== "/api/a" && url !== "/api/b") {
          throw new Error(`Chamada inesperada no teste: ${method} ${url}`);
        }
        if (callsTo("GET", url) > 1) return jsonResponse({ ok: true }); // repetição
        return new Promise<Response>((resolve) => {
          answer401.set(url, () => resolve(jsonResponse({}, 401)));
        });
      },
    );
    await installFresh();

    const a = apiFetch("/api/a");
    const b = apiFetch("/api/b");
    await vi.waitFor(() => expect(answer401.size).toBe(2));

    answer401.get("/api/a")?.();
    expect((await a).status).toBe(200);
    expect(callsTo("POST", "/api/auth/refresh")).toBe(1);

    answer401.get("/api/b")?.();
    expect((await b).status).toBe(200);
    expect(callsTo("POST", "/api/auth/refresh")).toBe(1);
    expect(callsTo("GET", "/api/b")).toBe(2);
  });

  it("pedido enviado DEPOIS de um refresh que recebe 401 faz o seu próprio refresh (a sessão de fato falhou)", async () => {
    route({
      "GET /api/a": [jsonResponse({}, 401), jsonResponse({ ok: true })],
      "GET /api/b": [jsonResponse({}, 401), jsonResponse({ ok: true })],
      "POST /api/auth/refresh": [jsonResponse(user)],
    });
    await installFresh();

    expect((await apiFetch("/api/a")).status).toBe(200);
    expect((await apiFetch("/api/b")).status).toBe(200);

    expect(callsTo("POST", "/api/auth/refresh")).toBe(2);
  });
});

describe("repetição em falha de rede", () => {
  beforeEach(() => {
    vi.useFakeTimers();
  });

  it("GET é repetido (500 ms e 1,5 s) até obter resposta", async () => {
    route({
      "GET /api/clients": [
        new TypeError("Failed to fetch"),
        new TypeError("Failed to fetch"),
        jsonResponse([{ id: 1 }]),
      ],
    });
    await installFresh();

    const promise = apiFetch("/api/clients");
    await vi.advanceTimersByTimeAsync(500);
    expect(callsTo("GET", "/api/clients")).toBe(2);
    await vi.advanceTimersByTimeAsync(1500);
    const response = await promise;

    expect(response.status).toBe(200);
    expect(callsTo("GET", "/api/clients")).toBe(3);
  });

  it("desiste após 3 tentativas totais e propaga o erro (sem laço infinito)", async () => {
    route({ "GET /api/clients": [new TypeError("Failed to fetch")] });
    await installFresh();

    const promise = apiFetch("/api/clients");
    const assertion = expect(promise).rejects.toThrow("Failed to fetch");
    await vi.advanceTimersByTimeAsync(10_000);
    await assertion;

    expect(callsTo("GET", "/api/clients")).toBe(3);
  });

  it("o retry vale para qualquer GET, inclusive fora da API (comportamento atual)", async () => {
    route({
      "GET https://viacep.com.br/ws/30130010/json/": [
        new TypeError("Failed to fetch"),
        jsonResponse({ cep: "30130-010" }),
      ],
    });
    await installFresh();

    const promise = apiFetch("https://viacep.com.br/ws/30130010/json/");
    await vi.advanceTimersByTimeAsync(500);
    const response = await promise;

    expect(response.status).toBe(200);
  });

  it.each([
    "POST",
    "PUT",
    "PATCH",
    "DELETE",
  ])("%s NÃO é repetido em erro de rede", async (method) => {
    route({ [`${method} /api/clients`]: [new TypeError("Failed to fetch")] });
    await installFresh();

    const promise = apiFetch("/api/clients", { method });
    const assertion = expect(promise).rejects.toThrow("Failed to fetch");
    await vi.advanceTimersByTimeAsync(10_000);
    await assertion;

    expect(callsTo(method, "/api/clients")).toBe(1);
  });

  it("método em minúsculas é tratado como o equivalente em maiúsculas", async () => {
    route({ "POST /api/clients": [new TypeError("Failed to fetch")] });
    await installFresh();

    const promise = apiFetch("/api/clients", { method: "post" });
    const assertion = expect(promise).rejects.toThrow("Failed to fetch");
    await vi.advanceTimersByTimeAsync(10_000);
    await assertion;

    expect(baseFetch).toHaveBeenCalledTimes(1);
  });
});

describe("403 PASSWORD_CHANGE_REQUIRED (troca de senha obrigatória)", () => {
  const pwdBody = {
    error: "Troca de senha obrigatória",
    message: "Troque sua senha temporária antes de continuar.",
    code: "PASSWORD_CHANGE_REQUIRED",
    erro: "PASSWORD_CHANGE_REQUIRED",
  };

  it("avisa a UI por evento, NÃO tenta refresh e devolve a resposta legível", async () => {
    route({ "GET /api/clients": [jsonResponse(pwdBody, 403)] });
    await installFresh();
    const listener = vi.fn();
    window.addEventListener("auth:password-change-required", listener);

    try {
      const response = await apiFetch("/api/clients");

      expect(response.status).toBe(403);
      expect(await response.json()).toEqual(pwdBody);
      expect(listener).toHaveBeenCalledTimes(1);
      expect(callsTo("POST", "/api/auth/refresh")).toBe(0);
      expect(callsTo("GET", "/api/clients")).toBe(1);
      expect(locationStub.href).toBe("http://localhost/dashboard");
    } finally {
      window.removeEventListener("auth:password-change-required", listener);
    }
  });

  it("403 comum (sem permissão) não dispara o evento", async () => {
    route({
      "GET /api/users/all": [
        jsonResponse({ error: "Acesso Negado", message: "Sem permissão" }, 403),
      ],
    });
    await installFresh();
    const listener = vi.fn();
    window.addEventListener("auth:password-change-required", listener);

    try {
      const response = await apiFetch("/api/users/all");
      expect(response.status).toBe(403);
      expect(listener).not.toHaveBeenCalled();
      expect(callsTo("POST", "/api/auth/refresh")).toBe(0);
    } finally {
      window.removeEventListener("auth:password-change-required", listener);
    }
  });

  it("403 sem corpo ou com corpo não-JSON não quebra nem dispara o evento", async () => {
    route({
      "GET /api/a": [new Response(null, { status: 403 })],
      "GET /api/b": [new Response("<html>403</html>", { status: 403 })],
    });
    await installFresh();
    const listener = vi.fn();
    window.addEventListener("auth:password-change-required", listener);

    try {
      expect((await apiFetch("/api/a")).status).toBe(403);
      expect((await apiFetch("/api/b")).status).toBe(403);
      expect(listener).not.toHaveBeenCalled();
    } finally {
      window.removeEventListener("auth:password-change-required", listener);
    }
  });

  it("403 de URL fora da API (mesmo com o código no corpo) é ignorado", async () => {
    route({ "GET https://viacep.com.br/x": [jsonResponse(pwdBody, 403)] });
    await installFresh();
    const listener = vi.fn();
    window.addEventListener("auth:password-change-required", listener);

    try {
      await apiFetch("https://viacep.com.br/x");
      expect(listener).not.toHaveBeenCalled();
    } finally {
      window.removeEventListener("auth:password-change-required", listener);
    }
  });

  it("403 em POST de escrita também avisa, sem repetir a escrita", async () => {
    route({ "POST /api/purchases/manual": [jsonResponse(pwdBody, 403)] });
    await installFresh();
    const listener = vi.fn();
    window.addEventListener("auth:password-change-required", listener);

    try {
      await apiFetch("/api/purchases/manual", {
        method: "POST",
        body: "{}",
      });
      expect(listener).toHaveBeenCalledTimes(1);
      expect(callsTo("POST", "/api/purchases/manual")).toBe(1);
    } finally {
      window.removeEventListener("auth:password-change-required", listener);
    }
  });
});

// ---------------------------------------------------------------------------------------------
// Etapa 4 (FRONT-009/018/022): verbos, tipos de corpo, erros, cancelamento e `window.fetch` nativo.
// ---------------------------------------------------------------------------------------------

describe("apiFetch — verbos, credenciais e cabeçalhos", () => {
  it.each([
    "GET",
    "POST",
    "PUT",
    "PATCH",
    "DELETE",
  ])("%s: envia o método, inclui cookies e devolve a resposta", async (method) => {
    route({ [`${method} /api/things`]: [jsonResponse({ ok: method })] });
    await installFresh();

    const response = await apiFetch("/api/things", {
      method,
      body: method === "GET" || method === "DELETE" ? undefined : "{}",
    });

    expect(await response.json()).toEqual({ ok: method });
    const init = baseFetch.mock.calls[0][1] as RequestInit;
    expect(init.method ?? "GET").toBe(method);
    expect(init.credentials).toBe("include");
  });

  it("corpo JSON em texto recebe Content-Type automaticamente; um já informado é respeitado", async () => {
    route({
      "POST /api/a": [jsonResponse({})],
      "POST /api/b": [jsonResponse({})],
    });
    await installFresh();

    await apiFetch("/api/a", { method: "POST", body: "{}" });
    await apiFetch("/api/b", {
      method: "POST",
      body: "x",
      headers: { "Content-Type": "text/plain" },
    });

    const a = new Headers((baseFetch.mock.calls[0][1] as RequestInit).headers);
    const b = new Headers((baseFetch.mock.calls[1][1] as RequestInit).headers);
    expect(a.get("Content-Type")).toBe("application/json");
    expect(b.get("Content-Type")).toBe("text/plain");
  });

  it("FormData não ganha Content-Type (o navegador define o boundary)", async () => {
    route({ "POST /api/upload": [jsonResponse({})] });
    await installFresh();

    await apiFetch("/api/upload", { method: "POST", body: new FormData() });

    const headers = new Headers(
      (baseFetch.mock.calls[0][1] as RequestInit).headers,
    );
    expect(headers.has("Content-Type")).toBe(false);
  });

  it("URL fora da API: sem credenciais (não vaza o cookie para terceiros)", async () => {
    route({ "GET https://viacep.com.br/ws/1/json/": [jsonResponse({})] });
    await installFresh();

    await apiFetch("https://viacep.com.br/ws/1/json/");

    const init = baseFetch.mock.calls[0][1] as RequestInit;
    expect(init.credentials).toBeUndefined();
  });
});

describe("apiJson / apiText / apiBlob — tipos de corpo", () => {
  async function helpers() {
    vi.resetModules();
    return import("./apiClient");
  }

  it("apiJson: corpo JSON", async () => {
    route({ "GET /api/x": [jsonResponse({ a: 1 })] });
    const { apiJson } = await helpers();

    expect(await apiJson("/api/x", "Falha")).toEqual({ a: 1 });
  });

  it("apiJson: resposta sem corpo (204/vazia) -> undefined, sem erro de parsing", async () => {
    route({
      "DELETE /api/x": [new Response(null, { status: 204 })],
      "PUT /api/y": [new Response("", { status: 200 })],
    });
    const { apiJson } = await helpers();

    expect(
      await apiJson("/api/x", "Falha", { method: "DELETE" }),
    ).toBeUndefined();
    expect(await apiJson("/api/y", "Falha", { method: "PUT" })).toBeUndefined();
  });

  it("apiJson: corpo não-JSON em 2xx -> InvalidResponseError (erro de parsing, não de rede)", async () => {
    route({ "GET /api/x": [new Response("<html>oi</html>", { status: 200 })] });
    const { apiJson } = await helpers();
    const { isInvalidResponseError, isNetworkError } = await import(
      "@/utils/common/httpError"
    );

    const error = await apiJson("/api/x", "Falha").catch((e) => e);

    expect(isInvalidResponseError(error)).toBe(true);
    expect(isNetworkError(error)).toBe(false);
  });

  it("apiText: devolve o texto", async () => {
    route({
      "POST /api/x": [new Response("Boleto cancelado", { status: 200 })],
    });
    const { apiText } = await helpers();

    expect(await apiText("/api/x", "Falha", { method: "POST" })).toBe(
      "Boleto cancelado",
    );
  });

  it("apiBlob: devolve o arquivo com o tipo recebido", async () => {
    route({
      "GET /api/x": [
        new Response(new Uint8Array([1, 2, 3]), {
          headers: { "Content-Type": "application/pdf" },
        }),
      ],
    });
    const { apiBlob } = await helpers();

    const blob = await apiBlob("/api/x", "Falha");

    expect(blob.size).toBe(3);
    expect(blob.type).toBe("application/pdf");
  });

  it("apiBlob: arquivo vazio é erro, não um download de 0 bytes", async () => {
    route({ "GET /api/x": [new Response(new Uint8Array(0), { status: 200 })] });
    const { apiBlob } = await helpers();
    const { isInvalidResponseError } = await import("@/utils/common/httpError");

    const error = await apiBlob("/api/x", "Falha").catch((e) => e);

    expect(isInvalidResponseError(error)).toBe(true);
    expect(error.message).toMatch(/vazio/i);
  });
});

describe("apiJson — erros HTTP preservam o que o backend disse", () => {
  async function failWith(status: number, body: unknown): Promise<ApiError> {
    route({ "POST /api/x": [jsonResponse(body, status)] });
    vi.resetModules();
    const { apiJson } = await import("./apiClient");
    return apiJson<never>("/api/x", "Falha genérica", { method: "POST" }).catch(
      (e) => e as ApiError,
    );
  }

  it("mensagem, status e requestId do backend", async () => {
    const error = await failWith(422, {
      error: "Erro de validação",
      message: "Número já usado",
      requestId: "rq-42",
    });

    expect(error.name).toBe("ApiError");
    expect(error.status).toBe(422);
    expect(error.message).toBe("Número já usado");
    expect(error.requestId).toBe("rq-42");
    expect(error.fromBackend).toBe(true);
  });

  it("`error` (título) nunca vira a mensagem; sem `message` cai no fallback com o status", async () => {
    const error = await failWith(500, { error: "Erro interno" });

    expect(error.message).toBe("Falha genérica (HTTP 500)");
    expect(error.message).not.toBe("Erro interno");
  });

  it("campos legados `mensagem` e `erro` continuam lidos", async () => {
    expect((await failWith(400, { mensagem: "legada" })).message).toBe(
      "legada",
    );
    expect((await failWith(400, { erro: "legado" })).message).toBe("legado");
  });

  it("retryAfter e code do backend são preservados", async () => {
    const error = await failWith(429, {
      message: "Muitas tentativas",
      retryAfter: 30,
      code: "RATE_LIMIT",
    });

    expect(error.retryAfter).toBe(30);
    expect(error.code).toBe("RATE_LIMIT");
  });

  it("stack trace/HTML no corpo não chega ao usuário", async () => {
    const error = await failWith(500, {
      message: "java.lang.NullPointerException\n\tat com.foo.Bar(Bar.java:10)",
    });

    expect(error.message).not.toMatch(/NullPointerException|Bar\.java/);
  });
});

describe("falhas sem resposta: rede, timeout e cancelamento são coisas diferentes", () => {
  it("rede em leitura: ApiTransportError(network) depois de esgotar as repetições", async () => {
    vi.useFakeTimers();
    route({ "GET /api/x": [new TypeError("Failed to fetch")] });
    await installFresh();

    const caught = apiFetch("/api/x").catch((e) => e);
    await vi.advanceTimersByTimeAsync(10_000);
    const error = await caught;

    const { isNetworkError, isTimeoutError, isAbortError } = await import(
      "@/utils/common/httpError"
    );
    expect(isNetworkError(error)).toBe(true);
    expect(isTimeoutError(error)).toBe(false);
    expect(isAbortError(error)).toBe(false);
    expect(callsTo("GET", "/api/x")).toBe(3);
  });

  it("timeout em leitura NÃO é repetido (3 tentativas de 30 s seriam 90 s de espera)", async () => {
    vi.useFakeTimers();
    baseFetch.mockImplementation(
      (_url: unknown, init?: RequestInit) =>
        new Promise((_res, rej) => {
          init?.signal?.addEventListener("abort", () =>
            rej(init.signal?.reason),
          );
        }),
    );
    await installFresh();

    const caught = apiFetch("/api/x", { timeoutMs: 1_000 }).catch((e) => e);
    await vi.advanceTimersByTimeAsync(20_000);
    const error = await caught;

    expect(error.name).toBe("TimeoutError");
    expect(baseFetch).toHaveBeenCalledTimes(1);
  });

  it("cancelamento NÃO é repetido nem vira erro de rede (antes o GET cancelado era repetido 2x)", async () => {
    vi.useFakeTimers();
    baseFetch.mockImplementation(
      (_url: unknown, init?: RequestInit) =>
        new Promise((_res, rej) => {
          init?.signal?.addEventListener("abort", () =>
            rej(init.signal?.reason),
          );
        }),
    );
    await installFresh();
    const controller = new AbortController();

    const caught = apiFetch("/api/x", { signal: controller.signal }).catch(
      (e) => e,
    );
    controller.abort();
    const error = await caught;
    await vi.advanceTimersByTimeAsync(10_000);

    const { isAbortError, isNetworkError } = await import(
      "@/utils/common/httpError"
    );
    expect(isAbortError(error)).toBe(true);
    expect(isNetworkError(error)).toBe(false);
    expect(baseFetch).toHaveBeenCalledTimes(1);
  });

  it("cancelar durante a espera entre repetições interrompe a espera", async () => {
    vi.useFakeTimers();
    route({ "GET /api/x": [new TypeError("Failed to fetch")] });
    await installFresh();
    const controller = new AbortController();

    const caught = apiFetch("/api/x", { signal: controller.signal }).catch(
      (e) => e,
    );
    await vi.advanceTimersByTimeAsync(100); // 1ª falha; aguardando os 500 ms
    controller.abort();
    const error = await caught;
    await vi.advanceTimersByTimeAsync(10_000);

    const { isAbortError } = await import("@/utils/common/httpError");
    expect(isAbortError(error)).toBe(true);
    expect(callsTo("GET", "/api/x")).toBe(1);
  });

  it("escrita sem resposta: resultado incerto e UMA única tentativa", async () => {
    vi.useFakeTimers();
    route({ "POST /api/boleto": [new TypeError("Failed to fetch")] });
    await installFresh();

    const caught = apiFetch("/api/boleto", { method: "POST" }).catch((e) => e);
    await vi.advanceTimersByTimeAsync(10_000);
    const error = await caught;

    const { isOutcomeUncertain } = await import("@/utils/common/httpError");
    expect(isOutcomeUncertain(error)).toBe(true);
    expect(callsTo("POST", "/api/boleto")).toBe(1);
  });

  it("timeout de escrita: resultado incerto e nenhuma repetição, mesmo esperando muito", async () => {
    vi.useFakeTimers();
    baseFetch.mockImplementation(
      (_url: unknown, init?: RequestInit) =>
        new Promise((_res, rej) => {
          init?.signal?.addEventListener("abort", () =>
            rej(init.signal?.reason),
          );
        }),
    );
    await installFresh();

    const caught = apiFetch("/api/nf", {
      method: "POST",
      timeoutMs: 1_000,
    }).catch((e) => e);
    await vi.advanceTimersByTimeAsync(120_000);
    const error = await caught;

    const { isOutcomeUncertain, isTimeoutError } = await import(
      "@/utils/common/httpError"
    );
    expect(isTimeoutError(error)).toBe(true);
    expect(isOutcomeUncertain(error)).toBe(true);
    expect(baseFetch).toHaveBeenCalledTimes(1);
  });
});

describe("FRONT-018 — window.fetch continua nativo", () => {
  it("importar e usar o cliente NÃO substitui window.fetch", async () => {
    route({ "GET /api/x": [jsonResponse({})] });
    const before = window.fetch;
    await installFresh();

    await apiFetch("/api/x");

    expect(window.fetch).toBe(before);
    expect(globalThis.fetch).toBe(before);
  });

  it("não existe mais instalador global de interceptor", async () => {
    const mod = await import("./apiClient");
    expect(Object.keys(mod)).not.toContain("installFetchInterceptor");
  });

  it("chamada direta a fetch (biblioteca externa/Next) com 401 NÃO aciona refresh nem redireciona", async () => {
    route({ "GET /api/clients": [jsonResponse({}, 401)] });
    await installFresh();

    const response = await window.fetch("/api/clients");

    expect(response.status).toBe(401);
    expect(callsTo("POST", "/api/auth/refresh")).toBe(0);
    expect(locationStub.href).toBe("http://localhost/dashboard");
  });

  it("uma chamada pelo cliente com 401 faz exatamente UM refresh (sem interceptação duplicada)", async () => {
    route({
      "GET /api/clients": [jsonResponse({}, 401), jsonResponse([{ id: 1 }])],
      "POST /api/auth/refresh": [jsonResponse(user)],
    });
    await installFresh();

    const response = await apiFetch("/api/clients");

    expect(response.status).toBe(200);
    expect(callsTo("POST", "/api/auth/refresh")).toBe(1);
    expect(callsTo("GET", "/api/clients")).toBe(2);
  });
});

// ---------------------------------------------------------------------------------------------
// Etapa 4.1 (PEND-02): cancelamento propagado a todas as tentativas do retry de GET.
// ---------------------------------------------------------------------------------------------

describe("retry de GET e cancelamento", () => {
  beforeEach(() => {
    vi.useFakeTimers();
  });

  async function modules() {
    await installFresh();
    return import("@/utils/common/httpError");
  }

  it("retry funciona: falha, espera 500 ms e a 2ª tentativa devolve a resposta", async () => {
    route({
      "GET /api/x": [new TypeError("Failed to fetch"), jsonResponse({ ok: 1 })],
    });
    await installFresh();

    const promise = apiFetch("/api/x");
    await vi.advanceTimersByTimeAsync(500);

    expect((await promise).status).toBe(200);
    expect(callsTo("GET", "/api/x")).toBe(2);
  });

  it("todas as tentativas falham: 3 chamadas e o erro de rede é propagado", async () => {
    route({ "GET /api/x": [new TypeError("Failed to fetch")] });
    const { isNetworkError } = await modules();

    const caught = apiFetch("/api/x").catch((e) => e);
    await vi.advanceTimersByTimeAsync(5_000);

    expect(isNetworkError(await caught)).toBe(true);
    expect(callsTo("GET", "/api/x")).toBe(3);
  });

  it("cancelado ANTES da primeira tentativa: nenhuma chamada é feita", async () => {
    route({ "GET /api/x": [jsonResponse({})] });
    const { isAbortError } = await modules();
    const controller = new AbortController();
    controller.abort();

    const error = await apiFetch("/api/x", { signal: controller.signal }).catch(
      (e) => e,
    );

    expect(isAbortError(error)).toBe(true);
    expect(baseFetch).not.toHaveBeenCalled();
  });

  it("cancelado ENTRE as tentativas (na espera de 500 ms): a 2ª tentativa nunca acontece", async () => {
    route({ "GET /api/x": [new TypeError("Failed to fetch")] });
    const { isAbortError } = await modules();
    const controller = new AbortController();

    const caught = apiFetch("/api/x", { signal: controller.signal }).catch(
      (e) => e,
    );
    await vi.advanceTimersByTimeAsync(499); // ainda na 1ª espera
    controller.abort();
    await vi.advanceTimersByTimeAsync(10_000);

    expect(isAbortError(await caught)).toBe(true);
    expect(callsTo("GET", "/api/x")).toBe(1);
    expect(vi.getTimerCount()).toBe(0); // sem timer de espera pendente
  });

  it("cancelado durante a 2ª tentativa em andamento: não há 3ª", async () => {
    let attempt = 0;
    baseFetch.mockImplementation((_u: unknown, init?: RequestInit) => {
      attempt += 1;
      if (attempt === 1)
        return Promise.reject(new TypeError("Failed to fetch"));
      return new Promise((_res, rej) => {
        init?.signal?.addEventListener("abort", () => rej(init.signal?.reason));
      });
    });
    const { isAbortError } = await modules();
    const controller = new AbortController();

    const caught = apiFetch("/api/x", { signal: controller.signal }).catch(
      (e) => e,
    );
    await vi.advanceTimersByTimeAsync(500); // 2ª tentativa começa e fica pendente
    expect(attempt).toBe(2);
    controller.abort();
    await vi.advanceTimersByTimeAsync(10_000);

    expect(isAbortError(await caught)).toBe(true);
    expect(attempt).toBe(2);
  });

  it("cancelado durante a requisição (1ª tentativa): sem retry e sem erro de rede", async () => {
    baseFetch.mockImplementation(
      (_u: unknown, init?: RequestInit) =>
        new Promise((_res, rej) => {
          init?.signal?.addEventListener("abort", () =>
            rej(init.signal?.reason),
          );
        }),
    );
    const { isAbortError, isNetworkError } = await modules();
    const controller = new AbortController();

    const caught = apiFetch("/api/x", { signal: controller.signal }).catch(
      (e) => e,
    );
    controller.abort();
    await vi.advanceTimersByTimeAsync(10_000);
    const error = await caught;

    expect(isAbortError(error)).toBe(true);
    expect(isNetworkError(error)).toBe(false);
    expect(baseFetch).toHaveBeenCalledTimes(1);
  });

  it("consulta substituída por outra: só a antiga é cancelada; a nova completa", async () => {
    let calls = 0;
    baseFetch.mockImplementation((_u: unknown, init?: RequestInit) => {
      calls += 1;
      if (calls === 1) {
        return new Promise((_res, rej) => {
          init?.signal?.addEventListener("abort", () =>
            rej(init.signal?.reason),
          );
        });
      }
      return Promise.resolve(jsonResponse({ nova: true }));
    });
    const { isAbortError } = await modules();
    const antiga = new AbortController();

    const old = apiFetch("/api/x?f=a", { signal: antiga.signal }).catch(
      (e) => e,
    );
    antiga.abort(); // o hook cancela a anterior ao disparar a nova
    const novo = await apiFetch("/api/x?f=ab");

    expect(isAbortError(await old)).toBe(true);
    expect(await novo.json()).toEqual({ nova: true });
  });

  it("401 + cancelado antes do refresh: nenhuma rotação de refresh é gasta", async () => {
    let release!: () => void;
    const gate = new Promise<void>((r) => {
      release = r;
    });
    baseFetch.mockImplementation(async (u: unknown) => {
      if (String(u) === "/api/x") {
        await gate;
        return jsonResponse({}, 401);
      }
      throw new Error("chamada inesperada");
    });
    const { isAbortError } = await modules();
    const controller = new AbortController();

    const caught = apiFetch("/api/x", { signal: controller.signal }).catch(
      (e) => e,
    );
    await vi.advanceTimersByTimeAsync(0);
    controller.abort(); // usuário saiu da tela enquanto o 401 vinha a caminho
    release();
    await vi.advanceTimersByTimeAsync(0);

    expect(isAbortError(await caught)).toBe(true);
    expect(callsTo("POST", "/api/auth/refresh")).toBe(0);
  });

  it("escrita nunca ganha retry, nem com sinal ativo", async () => {
    route({ "POST /api/x": [new TypeError("Failed to fetch")] });
    await installFresh();
    const controller = new AbortController();

    const caught = apiFetch("/api/x", {
      method: "POST",
      signal: controller.signal,
    }).catch((e) => e);
    await vi.advanceTimersByTimeAsync(10_000);
    await caught;

    expect(callsTo("POST", "/api/x")).toBe(1);
  });
});

// ---------------------------------------------------------------------------------------------
// Etapa 4.1 (PEND-03): o corpo lento também respeita o prazo, vista pelos helpers de resposta.
// ---------------------------------------------------------------------------------------------

describe("helpers de resposta com corpo que trava", () => {
  const stalledBody = (status = 200) =>
    new Response(new ReadableStream({ start() {} }), { status });

  beforeEach(() => {
    vi.useFakeTimers();
  });

  it("apiJson: 200 recebido, corpo travado -> TimeoutError (e incerto numa ESCRITA)", async () => {
    baseFetch.mockResolvedValue(stalledBody());
    await installFresh();
    const { apiJson } = await import("./apiClient");
    const { isTimeoutError, isOutcomeUncertain } = await import(
      "@/utils/common/httpError"
    );

    const caught = apiJson("/api/x", "Falha", {
      method: "POST",
      timeoutMs: 2_000,
    }).catch((e) => e);
    await vi.advanceTimersByTimeAsync(2_000);
    const error = await caught;

    expect(isTimeoutError(error)).toBe(true);
    expect(isOutcomeUncertain(error)).toBe(true);
    expect(baseFetch).toHaveBeenCalledTimes(1); // sem retry
  });

  it("apiText e apiJson de LEITURA com corpo travado: timeout sem ser incerto", async () => {
    baseFetch.mockResolvedValue(stalledBody());
    await installFresh();
    const { apiText } = await import("./apiClient");
    const { isTimeoutError, isOutcomeUncertain } = await import(
      "@/utils/common/httpError"
    );

    const caught = apiText("/api/x", "Falha", { timeoutMs: 1_000 }).catch(
      (e) => e,
    );
    await vi.advanceTimersByTimeAsync(1_000);
    const error = await caught;

    expect(isTimeoutError(error)).toBe(true);
    expect(isOutcomeUncertain(error)).toBe(false);
  });

  it("apiBlob usa o prazo de TRANSFERÊNCIA (120 s) no corpo: 60 s não bastam para expirar", async () => {
    baseFetch.mockResolvedValue(stalledBody());
    await installFresh();
    const { apiBlob } = await import("./apiClient");
    const { isTimeoutError } = await import("@/utils/common/httpError");

    let settled = false;
    const caught = apiBlob("/api/x", "Falha").catch((e) => {
      settled = true;
      return e;
    });
    await vi.advanceTimersByTimeAsync(60_000);
    expect(settled).toBe(false);
    await vi.advanceTimersByTimeAsync(60_000);

    expect(isTimeoutError(await caught)).toBe(true);
  });

  it("erro HTTP com corpo travado também expira (não pendura o tratamento do erro)", async () => {
    baseFetch.mockResolvedValue(stalledBody(500));
    await installFresh();
    const { apiJson } = await import("./apiClient");

    const caught = apiJson("/api/x", "Falha", { timeoutMs: 1_000 }).catch(
      (e) => e,
    );
    await vi.advanceTimersByTimeAsync(1_000);
    const error = await caught;

    // readApiError lê o corpo com o prazo vigente; sem corpo útil, cai no fallback com o status.
    expect((error as Error).message).toBe("Falha (HTTP 500)");
  });

  it("erro 500 com corpo que termina: mensagem do backend preservada (corpo lido uma vez, clone intacto)", async () => {
    baseFetch.mockResolvedValue(
      new Response(JSON.stringify({ message: "Quebrou", requestId: "rq-3" }), {
        status: 500,
      }),
    );
    await installFresh();
    const { apiJson } = await import("./apiClient");

    const error = await apiJson("/api/x", "Falha").catch((e) => e);

    expect((error as Error).message).toBe("Quebrou");
    expect((error as { requestId?: string }).requestId).toBe("rq-3");
  });
});
