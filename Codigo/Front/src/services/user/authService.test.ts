import { describe, expect, it, vi } from "vitest";
import { callUrl, jsonResponse, stubFetch } from "@/test/http";
import { authService, LoginError } from "./authService";

const user = {
  id: 1,
  username: "gestor",
  name: "Gestor",
  roles: ["MANAGER"],
  environment: "LOCAL",
};

describe("authService.login", () => {
  it("envia credenciais por POST /auth com cookies e devolve o usuário", async () => {
    const fetchMock = stubFetch(async () => jsonResponse(user));

    const result = await authService.login({
      username: "gestor",
      password: "segredo-fake",
    });

    expect(result).toEqual(user);
    expect(callUrl(fetchMock, 0)).toBe("/api/auth");
    const init = fetchMock.mock.calls[0][1] as RequestInit;
    expect(init.method).toBe("POST");
    expect(init.credentials).toBe("include");
    expect(init.headers).toEqual({ "Content-Type": "application/json" });
    expect(JSON.parse(init.body as string)).toEqual({
      username: "gestor",
      password: "segredo-fake",
    });
  });

  it("falha com LoginError usando a mensagem do backend (campo message)", async () => {
    stubFetch(async () =>
      jsonResponse({ message: "Usuário ou senha inválidos" }, 401),
    );
    vi.spyOn(console, "error").mockImplementation(() => {});

    const error = await authService
      .login({ username: "x", password: "y" })
      .catch((e) => e);

    expect(error).toBeInstanceOf(LoginError);
    expect(error.message).toBe("Usuário ou senha inválidos");
    expect(error.retryAfter).toBeUndefined();
  });

  it("aceita a mensagem no campo erro", async () => {
    stubFetch(async () => jsonResponse({ erro: "Credenciais inválidas" }, 401));
    vi.spyOn(console, "error").mockImplementation(() => {});

    await expect(
      authService.login({ username: "x", password: "y" }),
    ).rejects.toThrow("Credenciais inválidas");
  });

  it("expõe retryAfter (segundos) quando o backend bloqueia por tentativas", async () => {
    stubFetch(async () =>
      jsonResponse(
        { message: "Tente novamente mais tarde", retryAfter: 120 },
        429,
      ),
    );
    vi.spyOn(console, "error").mockImplementation(() => {});

    const error = await authService
      .login({ username: "x", password: "y" })
      .catch((e) => e);

    expect(error).toBeInstanceOf(LoginError);
    expect(error.retryAfter).toBe(120);
  });

  it("ignora retryAfter que não seja número", async () => {
    stubFetch(async () =>
      jsonResponse({ message: "Bloqueado", retryAfter: "120" }, 429),
    );
    vi.spyOn(console, "error").mockImplementation(() => {});

    const error = await authService
      .login({ username: "x", password: "y" })
      .catch((e) => e);

    expect(error.retryAfter).toBeUndefined();
  });

  it("usa mensagem genérica com o status quando o corpo não é JSON", async () => {
    stubFetch(async () => new Response("<html>erro</html>", { status: 502 }));
    vi.spyOn(console, "error").mockImplementation(() => {});

    await expect(
      authService.login({ username: "x", password: "y" }),
    ).rejects.toThrow("Erro ao fazer login: 502");
  });

  it("não repassa mensagem suspeita (stack trace) do backend", async () => {
    stubFetch(async () =>
      jsonResponse(
        {
          message: "java.lang.NullPointerException at com.foo.Bar(Bar.java:1)",
        },
        500,
      ),
    );
    vi.spyOn(console, "error").mockImplementation(() => {});

    await expect(
      authService.login({ username: "x", password: "y" }),
    ).rejects.toThrow("Erro ao fazer login: 500");
  });

  it("propaga erro de rede", async () => {
    stubFetch(async () => {
      throw new TypeError("Failed to fetch");
    });
    vi.spyOn(console, "error").mockImplementation(() => {});

    await expect(
      authService.login({ username: "x", password: "y" }),
    ).rejects.toThrow("Failed to fetch");
  });
});

describe.each([
  ["me", "GET", "/api/auth/me"],
  ["refresh", "POST", "/api/auth/refresh"],
] as const)("authService.%s", (method, verb, url) => {
  it(`chama ${verb} ${url} com cookies`, async () => {
    const fetchMock = stubFetch(async () => jsonResponse(user));

    await authService[method]();

    expect(callUrl(fetchMock, 0)).toBe(url);
    const init = fetchMock.mock.calls[0][1] as RequestInit;
    expect(init.method).toBe(verb);
    expect(init.credentials).toBe("include");
  });

  it("200 com usuário -> authenticated", async () => {
    stubFetch(async () => jsonResponse(user));
    expect(await authService[method]()).toEqual({
      status: "authenticated",
      user,
    });
  });

  it("200 com corpo null -> unauthenticated", async () => {
    stubFetch(async () => jsonResponse(null));
    expect(await authService[method]()).toEqual({ status: "unauthenticated" });
  });

  it("200 sem corpo/JSON inválido -> unauthenticated", async () => {
    stubFetch(async () => new Response("não é json", { status: 200 }));
    expect(await authService[method]()).toEqual({ status: "unauthenticated" });
  });

  it("401 -> unauthenticated", async () => {
    stubFetch(async () => jsonResponse({ erro: "expirada" }, 401));
    expect(await authService[method]()).toEqual({ status: "unauthenticated" });
  });

  it.each([
    403, 429, 500, 503,
  ])("%i -> unavailable (nunca vira logout)", async (status) => {
    stubFetch(async () => jsonResponse({}, status));
    expect(await authService[method]()).toEqual({ status: "unavailable" });
  });

  it("erro de rede -> unavailable, sem lançar", async () => {
    stubFetch(async () => {
      throw new TypeError("Failed to fetch");
    });
    expect(await authService[method]()).toEqual({ status: "unavailable" });
  });

  it("chamadas simultâneas compartilham uma única requisição", async () => {
    let resolve!: (r: Response) => void;
    const fetchMock = stubFetch(
      () =>
        new Promise<Response>((r) => {
          resolve = r;
        }),
    );

    const first = authService[method]();
    const second = authService[method]();
    resolve(jsonResponse(user));

    expect(await first).toEqual(await second);
    expect(fetchMock).toHaveBeenCalledTimes(1);
  });

  it("depois de concluída, uma nova chamada faz nova requisição", async () => {
    const fetchMock = stubFetch(async () => jsonResponse(user));
    await authService[method]();
    await authService[method]();
    expect(fetchMock).toHaveBeenCalledTimes(2);
  });
});

describe("authService.logout", () => {
  it("chama POST /auth/logout com cookies", async () => {
    const fetchMock = stubFetch(async () => jsonResponse({}));
    // jsdom não implementa navegação; o redirecionamento é coberto pelo fluxo do AuthContext.
    vi.spyOn(console, "error").mockImplementation(() => {});

    await authService.logout();

    expect(callUrl(fetchMock, 0)).toBe("/api/auth/logout");
    const init = fetchMock.mock.calls[0][1] as RequestInit;
    expect(init.method).toBe("POST");
    expect(init.credentials).toBe("include");
  });

  it("não lança quando a requisição de logout falha", async () => {
    stubFetch(async () => {
      throw new TypeError("Failed to fetch");
    });
    vi.spyOn(console, "error").mockImplementation(() => {});

    await expect(authService.logout()).resolves.toBeUndefined();
  });
});
