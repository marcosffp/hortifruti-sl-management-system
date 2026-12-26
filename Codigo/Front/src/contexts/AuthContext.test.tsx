import { act, renderHook, waitFor } from "@testing-library/react";
import type { ReactNode } from "react";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { jsonResponse } from "@/test/http";
import { AuthProvider, useAuth } from "./AuthContext";

const routerMock = { push: vi.fn(), replace: vi.fn(), refresh: vi.fn() };
let currentPathname = "/dashboard";

vi.mock("next/navigation", () => ({
  useRouter: () => routerMock,
  usePathname: () => currentPathname,
}));

const manager = {
  id: 1,
  username: "gestor",
  name: "Gestor Fake",
  roles: ["MANAGER"],
  environment: "LOCAL",
};

type Reply = Response | Error;
type Handler = () => Reply | Promise<Reply>;

let handlers: Record<string, Handler>;
let fetchMock: ReturnType<typeof vi.fn>;
let location: { href: string; pathname: string };

function installFetch(table: Record<string, Handler>) {
  handlers = table;
  fetchMock = vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
    const key = `${init?.method ?? "GET"} ${String(input)}`;
    const handler = handlers[key];
    if (!handler) throw new Error(`Chamada inesperada no teste: ${key}`);
    const reply = await handler();
    if (reply instanceof Error) throw reply;
    return reply;
  });
  vi.stubGlobal("fetch", fetchMock);
}

function calls(key: string) {
  return fetchMock.mock.calls.filter(
    ([input, init]) =>
      `${(init as RequestInit | undefined)?.method ?? "GET"} ${String(input)}` ===
      key,
  ).length;
}

const wrapper = ({ children }: { children: ReactNode }) => (
  <AuthProvider>{children}</AuthProvider>
);

beforeEach(() => {
  currentPathname = "/dashboard";
  location = { href: "http://localhost/dashboard", pathname: "/dashboard" };
  vi.stubGlobal("location", location);
  vi.spyOn(console, "error").mockImplementation(() => {});
});

describe("inicialização e recuperação da sessão", () => {
  it("começa carregando e não autenticado", async () => {
    installFetch({ "GET /api/auth/me": () => jsonResponse(manager) });

    const { result } = renderHook(() => useAuth(), { wrapper });

    expect(result.current.isLoading).toBe(true);
    expect(result.current.isAuthenticated).toBe(false);
    await waitFor(() => expect(result.current.isLoading).toBe(false));
  });

  it("authenticated: aplica usuário, papéis e ambiente", async () => {
    installFetch({ "GET /api/auth/me": () => jsonResponse(manager) });

    const { result } = renderHook(() => useAuth(), { wrapper });
    await waitFor(() => expect(result.current.isLoading).toBe(false));

    expect(result.current.isAuthenticated).toBe(true);
    expect(result.current.userName).toBe("Gestor Fake");
    expect(result.current.userRoles).toEqual(["MANAGER"]);
    expect(result.current.environment).toBe("LOCAL");
    expect(result.current.hasRole("MANAGER")).toBe(true);
    expect(result.current.hasRole("EMPLOYEE")).toBe(false);
    expect(calls("POST /api/auth/refresh")).toBe(0);
  });

  it("unauthenticated em página protegida: tenta refresh e, se recusado, fica deslogado", async () => {
    installFetch({
      "GET /api/auth/me": () => jsonResponse(null),
      "POST /api/auth/refresh": () => jsonResponse({}, 401),
    });

    const { result } = renderHook(() => useAuth(), { wrapper });
    await waitFor(() => expect(result.current.isLoading).toBe(false));

    expect(result.current.isAuthenticated).toBe(false);
    expect(result.current.userName).toBe("");
    expect(result.current.userRoles).toEqual([]);
    expect(calls("POST /api/auth/refresh")).toBe(1);
  });

  it("refresh bem-sucedido recupera a sessão", async () => {
    installFetch({
      "GET /api/auth/me": () => jsonResponse({}, 401),
      "POST /api/auth/refresh": () => jsonResponse(manager),
    });

    const { result } = renderHook(() => useAuth(), { wrapper });
    await waitFor(() => expect(result.current.isAuthenticated).toBe(true));

    expect(result.current.userName).toBe("Gestor Fake");
  });

  it("em página pública (/login) sem sessão não tenta refresh", async () => {
    currentPathname = "/login";
    installFetch({ "GET /api/auth/me": () => jsonResponse(null) });

    const { result } = renderHook(() => useAuth(), { wrapper });
    await waitFor(() => expect(result.current.isLoading).toBe(false));

    expect(result.current.isAuthenticated).toBe(false);
    expect(calls("POST /api/auth/refresh")).toBe(0);
  });
});

describe("backend indisponível (unavailable)", () => {
  beforeEach(() => {
    vi.useFakeTimers();
  });

  it("repete após 2s, 5s e 10s e depois desiste SEM deslogar nem chamar /auth/logout", async () => {
    installFetch({ "GET /api/auth/me": () => jsonResponse({}, 503) });

    const { result } = renderHook(() => useAuth(), { wrapper });
    await act(async () => {
      await vi.advanceTimersByTimeAsync(0);
    });
    expect(calls("GET /api/auth/me")).toBe(1);
    expect(result.current.isLoading).toBe(true);

    await act(async () => {
      await vi.advanceTimersByTimeAsync(2000);
    });
    expect(calls("GET /api/auth/me")).toBe(2);

    await act(async () => {
      await vi.advanceTimersByTimeAsync(5000);
    });
    expect(calls("GET /api/auth/me")).toBe(3);

    await act(async () => {
      await vi.advanceTimersByTimeAsync(10_000);
    });
    expect(calls("GET /api/auth/me")).toBe(4);

    expect(result.current.isLoading).toBe(false);
    expect(result.current.isAuthenticated).toBe(false);
    expect(
      fetchMock.mock.calls.some(([url]) =>
        String(url).includes("/auth/logout"),
      ),
    ).toBe(false);
    expect(routerMock.push).not.toHaveBeenCalled();

    // Sem novas tentativas depois de desistir.
    await act(async () => {
      await vi.advanceTimersByTimeAsync(60_000);
    });
    expect(calls("GET /api/auth/me")).toBe(4);
  });

  it("se o backend voltar numa das tentativas, a sessão é recuperada", async () => {
    let attempt = 0;
    installFetch({
      "GET /api/auth/me": () =>
        ++attempt < 2
          ? new TypeError("Failed to fetch")
          : jsonResponse(manager),
    });

    const { result } = renderHook(() => useAuth(), { wrapper });
    await act(async () => {
      await vi.advanceTimersByTimeAsync(0);
    });
    expect(result.current.isAuthenticated).toBe(false);

    await act(async () => {
      await vi.advanceTimersByTimeAsync(2000);
    });

    expect(result.current.isLoading).toBe(false);
    expect(result.current.isAuthenticated).toBe(true);
  });

  it("refresh indisponível também entra no ciclo de tentativas", async () => {
    installFetch({
      "GET /api/auth/me": () => jsonResponse(null),
      "POST /api/auth/refresh": () => jsonResponse({}, 500),
    });

    const { result } = renderHook(() => useAuth(), { wrapper });
    await act(async () => {
      await vi.advanceTimersByTimeAsync(20_000);
    });

    expect(calls("POST /api/auth/refresh")).toBe(4);
    expect(result.current.isLoading).toBe(false);
    expect(result.current.isAuthenticated).toBe(false);
  });

  it("mantém o último estado conhecido quando uma rechecagem fica indisponível", async () => {
    installFetch({ "GET /api/auth/me": () => jsonResponse(manager) });
    const { result, rerender } = renderHook(() => useAuth(), { wrapper });
    await act(async () => {
      await vi.advanceTimersByTimeAsync(0);
    });
    expect(result.current.isAuthenticated).toBe(true);

    handlers["GET /api/auth/me"] = () => jsonResponse({}, 503);
    currentPathname = "/lancamentos";
    rerender();
    await act(async () => {
      await vi.advanceTimersByTimeAsync(20_000);
    });

    expect(result.current.isAuthenticated).toBe(true);
    expect(result.current.userName).toBe("Gestor Fake");
    expect(result.current.isLoading).toBe(false);
  });

  it("uma checagem nova (troca de rota) invalida a anterior que ainda está tentando", async () => {
    installFetch({ "GET /api/auth/me": () => jsonResponse({}, 503) });
    const { result, rerender } = renderHook(() => useAuth(), { wrapper });
    await act(async () => {
      await vi.advanceTimersByTimeAsync(0);
    });

    handlers["GET /api/auth/me"] = () => jsonResponse(manager);
    currentPathname = "/lancamentos";
    rerender();
    await act(async () => {
      await vi.advanceTimersByTimeAsync(0);
    });
    expect(result.current.isAuthenticated).toBe(true);

    const meCalls = calls("GET /api/auth/me");
    await act(async () => {
      await vi.advanceTimersByTimeAsync(20_000);
    });
    // A checagem antiga não volta a fazer requisições depois de abandonada.
    expect(calls("GET /api/auth/me")).toBe(meCalls);
    expect(result.current.isAuthenticated).toBe(true);
  });
});

describe("refresh silencioso", () => {
  beforeEach(() => {
    vi.useFakeTimers();
  });

  it("renova a cada 15 minutos enquanto autenticado", async () => {
    installFetch({
      "GET /api/auth/me": () => jsonResponse(manager),
      "POST /api/auth/refresh": () => jsonResponse(manager),
    });
    renderHook(() => useAuth(), { wrapper });
    await act(async () => {
      await vi.advanceTimersByTimeAsync(0);
    });
    expect(calls("POST /api/auth/refresh")).toBe(0);

    await act(async () => {
      await vi.advanceTimersByTimeAsync(15 * 60 * 1000);
    });
    expect(calls("POST /api/auth/refresh")).toBe(1);

    await act(async () => {
      await vi.advanceTimersByTimeAsync(15 * 60 * 1000);
    });
    expect(calls("POST /api/auth/refresh")).toBe(2);
  });

  it("não renova quando não há sessão", async () => {
    currentPathname = "/login";
    installFetch({ "GET /api/auth/me": () => jsonResponse(null) });
    renderHook(() => useAuth(), { wrapper });

    await act(async () => {
      await vi.advanceTimersByTimeAsync(45 * 60 * 1000);
    });

    expect(calls("POST /api/auth/refresh")).toBe(0);
  });

  it("para de renovar ao desmontar", async () => {
    installFetch({
      "GET /api/auth/me": () => jsonResponse(manager),
      "POST /api/auth/refresh": () => jsonResponse(manager),
    });
    const { unmount } = renderHook(() => useAuth(), { wrapper });
    await act(async () => {
      await vi.advanceTimersByTimeAsync(0);
    });

    unmount();
    await vi.advanceTimersByTimeAsync(60 * 60 * 1000);

    expect(calls("POST /api/auth/refresh")).toBe(0);
  });
});

describe("login", () => {
  it("sucesso: faz POST /auth, rechecka a sessão e devolve success", async () => {
    currentPathname = "/login";
    let logged = false;
    installFetch({
      "GET /api/auth/me": () =>
        logged ? jsonResponse(manager) : jsonResponse(null),
      "POST /api/auth": () => {
        logged = true;
        return jsonResponse(manager);
      },
    });
    const { result } = renderHook(() => useAuth(), { wrapper });
    await waitFor(() => expect(result.current.isLoading).toBe(false));

    let outcome: Awaited<ReturnType<typeof result.current.login>> | undefined;
    await act(async () => {
      outcome = await result.current.login("gestor", "senha-fake");
    });

    expect(outcome).toEqual({ success: true });
    expect(result.current.isAuthenticated).toBe(true);
    expect(result.current.userName).toBe("Gestor Fake");
    expect(result.current.isLoading).toBe(false);
  });

  it("credenciais inválidas: devolve a mensagem do backend e continua deslogado", async () => {
    currentPathname = "/login";
    installFetch({
      "GET /api/auth/me": () => jsonResponse(null),
      "POST /api/auth": () =>
        jsonResponse({ message: "Usuário ou senha inválidos" }, 401),
    });
    const { result } = renderHook(() => useAuth(), { wrapper });
    await waitFor(() => expect(result.current.isLoading).toBe(false));

    let outcome: Awaited<ReturnType<typeof result.current.login>> | undefined;
    await act(async () => {
      outcome = await result.current.login("gestor", "errada");
    });

    expect(outcome).toEqual({
      success: false,
      reason: "invalid-credentials",
      message: "Usuário ou senha inválidos",
      retryAfter: undefined,
    });
    expect(result.current.isAuthenticated).toBe(false);
    expect(result.current.isLoading).toBe(false);
  });

  it("bloqueio por tentativas: repassa retryAfter", async () => {
    currentPathname = "/login";
    installFetch({
      "GET /api/auth/me": () => jsonResponse(null),
      "POST /api/auth": () =>
        jsonResponse({ message: "Aguarde", retryAfter: 90 }, 429),
    });
    const { result } = renderHook(() => useAuth(), { wrapper });
    await waitFor(() => expect(result.current.isLoading).toBe(false));

    let outcome: Awaited<ReturnType<typeof result.current.login>> | undefined;
    await act(async () => {
      outcome = await result.current.login("gestor", "x");
    });

    expect(outcome).toMatchObject({ success: false, retryAfter: 90 });
  });

  it("falha de rede: success false com motivo 'network' (não parece senha errada)", async () => {
    currentPathname = "/login";
    installFetch({
      "GET /api/auth/me": () => jsonResponse(null),
      "POST /api/auth": () => new TypeError("Failed to fetch"),
    });
    const { result } = renderHook(() => useAuth(), { wrapper });
    await waitFor(() => expect(result.current.isLoading).toBe(false));

    let outcome: Awaited<ReturnType<typeof result.current.login>> | undefined;
    await act(async () => {
      outcome = await result.current.login("gestor", "x");
    });

    // Antes (FRONT-019) devolvia só `{ success: false }`, e a tela mostrava "Verifique suas
    // credenciais" também para rede caída.
    expect(outcome).toMatchObject({ success: false, reason: "network" });
    expect(outcome?.message).toMatch(/conectar ao servidor/i);
    expect(result.current.isAuthenticated).toBe(false);
  });
});

describe("logout", () => {
  it("chama /auth/logout, limpa o estado e navega para /login", async () => {
    installFetch({
      "GET /api/auth/me": () => jsonResponse(manager),
      "POST /api/auth/logout": () => jsonResponse({}),
    });
    const { result } = renderHook(() => useAuth(), { wrapper });
    await waitFor(() => expect(result.current.isAuthenticated).toBe(true));

    await act(async () => {
      await result.current.logout();
    });

    expect(calls("POST /api/auth/logout")).toBe(1);
    expect(result.current.isAuthenticated).toBe(false);
    expect(result.current.userName).toBe("");
    expect(result.current.userRoles).toEqual([]);
    expect(result.current.environment).toBe("");
    expect(routerMock.push).toHaveBeenCalledWith("/login");
    expect(location.href).toBe("/");
  });
});

describe("useAuth", () => {
  it("lança erro claro fora do AuthProvider", () => {
    expect(() => renderHook(() => useAuth())).toThrow(
      "useAuth deve ser usado dentro de um AuthProvider",
    );
  });
});

describe("troca de senha obrigatória (mustChangePassword)", () => {
  const temporary = { ...manager, mustChangePassword: true };

  it("/auth/me com mustChangePassword=true expõe a flag e o username", async () => {
    installFetch({ "GET /api/auth/me": () => jsonResponse(temporary) });

    const { result } = renderHook(() => useAuth(), { wrapper });
    await waitFor(() => expect(result.current.isLoading).toBe(false));

    expect(result.current.isAuthenticated).toBe(true);
    expect(result.current.mustChangePassword).toBe(true);
    expect(result.current.username).toBe("gestor");
  });

  it("usuário normal e resposta sem o campo: flag false", async () => {
    installFetch({
      "GET /api/auth/me": () =>
        jsonResponse({ ...manager, mustChangePassword: false }),
    });
    const { result, unmount } = renderHook(() => useAuth(), { wrapper });
    await waitFor(() => expect(result.current.isLoading).toBe(false));
    expect(result.current.mustChangePassword).toBe(false);
    unmount();

    installFetch({ "GET /api/auth/me": () => jsonResponse(manager) });
    const second = renderHook(() => useAuth(), { wrapper });
    await waitFor(() => expect(second.result.current.isLoading).toBe(false));
    expect(second.result.current.mustChangePassword).toBe(false);
  });

  it("login de conta com senha temporária: success e flag ativa depois da rechecagem", async () => {
    currentPathname = "/login";
    let logged = false;
    installFetch({
      "GET /api/auth/me": () =>
        logged ? jsonResponse(temporary) : jsonResponse(null),
      "POST /api/auth": () => {
        logged = true;
        return jsonResponse(temporary);
      },
    });
    const { result } = renderHook(() => useAuth(), { wrapper });
    await waitFor(() => expect(result.current.isLoading).toBe(false));

    await act(async () => {
      await result.current.login("gestor", "senha-temporaria");
    });

    expect(result.current.isAuthenticated).toBe(true);
    expect(result.current.mustChangePassword).toBe(true);
  });

  it("403 PASSWORD_CHANGE_REQUIRED recebido durante o uso reconsulta /auth/me e ativa a flag", async () => {
    let flagged = false;
    installFetch({
      "GET /api/auth/me": () =>
        jsonResponse({ ...manager, mustChangePassword: flagged }),
    });
    const { result } = renderHook(() => useAuth(), { wrapper });
    await waitFor(() => expect(result.current.isAuthenticated).toBe(true));
    expect(result.current.mustChangePassword).toBe(false);

    flagged = true;
    await act(async () => {
      window.dispatchEvent(new CustomEvent("auth:password-change-required"));
    });

    await waitFor(() => expect(result.current.mustChangePassword).toBe(true));
    expect(result.current.isAuthenticated).toBe(true);
  });

  it("o evento para de ser ouvido depois de desmontar", async () => {
    installFetch({ "GET /api/auth/me": () => jsonResponse(manager) });
    const { result, unmount } = renderHook(() => useAuth(), { wrapper });
    await waitFor(() => expect(result.current.isAuthenticated).toBe(true));
    unmount();
    const before = calls("GET /api/auth/me");

    window.dispatchEvent(new CustomEvent("auth:password-change-required"));
    await new Promise((resolve) => setTimeout(resolve, 20));

    expect(calls("GET /api/auth/me")).toBe(before);
  });

  it("completePasswordChange descarta a sessão local (o backend derrubou todas as sessões)", async () => {
    installFetch({ "GET /api/auth/me": () => jsonResponse(temporary) });
    const { result } = renderHook(() => useAuth(), { wrapper });
    await waitFor(() => expect(result.current.mustChangePassword).toBe(true));

    act(() => {
      result.current.completePasswordChange();
    });

    expect(result.current.isAuthenticated).toBe(false);
    expect(result.current.mustChangePassword).toBe(false);
    expect(result.current.username).toBe("");
    expect(result.current.userRoles).toEqual([]);
  });

  it("indisponibilidade do backend não derruba a flag já conhecida", async () => {
    vi.useFakeTimers();
    installFetch({ "GET /api/auth/me": () => jsonResponse(temporary) });
    const { result, rerender } = renderHook(() => useAuth(), { wrapper });
    await act(async () => {
      await vi.advanceTimersByTimeAsync(0);
    });
    expect(result.current.mustChangePassword).toBe(true);

    handlers["GET /api/auth/me"] = () => jsonResponse({}, 503);
    currentPathname = "/lancamentos";
    rerender();
    await act(async () => {
      await vi.advanceTimersByTimeAsync(20_000);
    });

    expect(result.current.isAuthenticated).toBe(true);
    expect(result.current.mustChangePassword).toBe(true);
  });
});
