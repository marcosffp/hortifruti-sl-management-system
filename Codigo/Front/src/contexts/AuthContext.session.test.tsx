/**
 * FRONT-019 — o login só vale quando `/auth/me` confirma a sessão.
 *
 * O `POST /auth` responder 2xx prova apenas que as credenciais foram aceitas. Se o cookie
 * HttpOnly não for gravado/enviado (ou o backend cair logo depois), o usuário NÃO está autenticado
 * e a tela não pode dizer "login realizado" nem navegar para uma página protegida.
 *
 * Nenhum teste fala com o backend real: `fetch` é substituído por uma tabela de respostas.
 */
import {
  act,
  render,
  renderHook,
  screen,
  waitFor,
} from "@testing-library/react";
import type { ReactNode } from "react";
import { beforeEach, describe, expect, it, vi } from "vitest";
import AuthGuard from "@/components/auth/AuthGuard";
import { jsonResponse } from "@/test/http";
import { AuthProvider, type LoginResult, useAuth } from "./AuthContext";

const routerMock = { push: vi.fn(), replace: vi.fn(), refresh: vi.fn() };
let currentPathname = "/login";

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
  mustChangePassword: false,
};
const temporary = { ...manager, mustChangePassword: true };

type Reply = Response | Error;
type Handler = () => Reply | Promise<Reply>;

let handlers: Record<string, Handler | Handler[]>;
let fetchMock: ReturnType<typeof vi.fn>;

/** Cada chave aceita um handler fixo ou uma fila (consumida em ordem; o último se repete). */
function installFetch(table: Record<string, Handler | Handler[]>) {
  handlers = table;
  fetchMock = vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
    const key = `${init?.method ?? "GET"} ${String(input)}`;
    const entry = handlers[key];
    if (!entry) throw new Error(`Chamada inesperada no teste: ${key}`);
    const handler = Array.isArray(entry)
      ? entry.length > 1
        ? entry.shift()
        : entry[0]
      : entry;
    const reply = await (handler as Handler)();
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

const noSession = () => jsonResponse(null);
const sessionOk = () => jsonResponse(manager);
const loginAccepted = () => jsonResponse(manager);

beforeEach(() => {
  currentPathname = "/login";
  routerMock.push.mockReset();
  routerMock.replace.mockReset();
  vi.stubGlobal("location", {
    href: "http://localhost/login",
    pathname: "/login",
  });
  vi.spyOn(console, "error").mockImplementation(() => {});
});

async function mountOnLogin() {
  const hook = renderHook(() => useAuth(), { wrapper });
  await waitFor(() => expect(hook.result.current.isLoading).toBe(false));
  return hook;
}

async function doLogin(
  hook: Awaited<ReturnType<typeof mountOnLogin>>,
  password = "senha-fake",
) {
  let outcome: LoginResult | undefined;
  await act(async () => {
    outcome = await hook.result.current.login("gestor", password);
  });
  return outcome as LoginResult;
}

describe("login: a sessão precisa ser confirmada por /auth/me", () => {
  it("login válido com sessão confirmada: autentica e confirma DEPOIS do POST", async () => {
    let logged = false;
    installFetch({
      "GET /api/auth/me": () => (logged ? sessionOk() : noSession()),
      "POST /api/auth": () => {
        logged = true;
        return loginAccepted();
      },
    });
    const hook = await mountOnLogin();

    const outcome = await doLogin(hook);

    expect(outcome).toEqual({ success: true });
    expect(hook.result.current.isAuthenticated).toBe(true);
    expect(hook.result.current.userName).toBe("Gestor Fake");
    // 1 consulta da carga inicial + 1 de confirmação depois do POST.
    expect(calls("GET /api/auth/me")).toBe(2);
    const order = fetchMock.mock.calls.map(
      ([url, init]) => `${(init as RequestInit)?.method ?? "GET"} ${url}`,
    );
    expect(order.lastIndexOf("GET /api/auth/me")).toBeGreaterThan(
      order.indexOf("POST /api/auth"),
    );
  });

  it("REGRESSÃO: login 2xx mas /auth/me diz que não há sessão => NÃO é sucesso", async () => {
    installFetch({
      "GET /api/auth/me": noSession, // cookie não gravado/enviado
      "POST /api/auth": loginAccepted,
    });
    const hook = await mountOnLogin();

    const outcome = await doLogin(hook);

    expect(outcome.success).toBe(false);
    expect(outcome.reason).toBe("session-not-established");
    expect(outcome.message).toMatch(/sessão não foi estabelecida/i);
    expect(hook.result.current.isAuthenticated).toBe(false);
    expect(hook.result.current.userName).toBe("");
    expect(hook.result.current.isLoading).toBe(false);
  });

  it("login 2xx mas /auth/me responde 401 => sessão não estabelecida", async () => {
    installFetch({
      "GET /api/auth/me": () => jsonResponse({ message: "Token ausente" }, 401),
      "POST /api/auth": loginAccepted,
    });
    const hook = await mountOnLogin();

    const outcome = await doLogin(hook);

    expect(outcome).toMatchObject({
      success: false,
      reason: "session-not-established",
    });
    expect(hook.result.current.isAuthenticated).toBe(false);
  });

  it("corpo ilegível no 2xx do POST não invalida um login que /auth/me confirma", async () => {
    let logged = false;
    installFetch({
      "GET /api/auth/me": () => (logged ? sessionOk() : noSession()),
      "POST /api/auth": () => {
        logged = true;
        return new Response("<html>ok</html>", { status: 200 });
      },
    });
    const hook = await mountOnLogin();

    const outcome = await doLogin(hook);

    expect(outcome.success).toBe(true);
    expect(hook.result.current.isAuthenticated).toBe(true);
  });

  it("credenciais inválidas (401): motivo próprio e /auth/me nem é consultado", async () => {
    installFetch({
      "GET /api/auth/me": noSession,
      "POST /api/auth": () =>
        jsonResponse({ message: "Usuário ou senha inválidos" }, 401),
    });
    const hook = await mountOnLogin();

    const outcome = await doLogin(hook, "errada");

    expect(outcome).toMatchObject({
      success: false,
      reason: "invalid-credentials",
      message: "Usuário ou senha inválidos",
    });
    expect(calls("GET /api/auth/me")).toBe(1); // só a carga inicial
    expect(hook.result.current.isAuthenticated).toBe(false);
  });

  it("bloqueio por tentativas (429 + retryAfter): motivo 'blocked'", async () => {
    installFetch({
      "GET /api/auth/me": noSession,
      "POST /api/auth": () =>
        jsonResponse({ message: "Aguarde", retryAfter: 90 }, 429),
    });
    const hook = await mountOnLogin();

    const outcome = await doLogin(hook);

    expect(outcome).toMatchObject({
      success: false,
      reason: "blocked",
      retryAfter: 90,
    });
  });

  it("backend indisponível no POST (503): mensagem de indisponibilidade, não de credencial", async () => {
    installFetch({
      "GET /api/auth/me": noSession,
      "POST /api/auth": () =>
        jsonResponse({ message: "Service Unavailable" }, 503),
    });
    const hook = await mountOnLogin();

    const outcome = await doLogin(hook);

    expect(outcome.success).toBe(false);
    expect(outcome.reason).toBe("unavailable");
    expect(outcome.message).toMatch(/indispon/i);
    expect(outcome.message).not.toMatch(/credenciais|senha/i);
    expect(hook.result.current.isAuthenticated).toBe(false);
  });

  it("rede caída no POST: motivo 'network', não 'verifique suas credenciais'", async () => {
    installFetch({
      "GET /api/auth/me": noSession,
      "POST /api/auth": () => new TypeError("Failed to fetch"),
    });
    const hook = await mountOnLogin();

    const outcome = await doLogin(hook);

    expect(outcome).toMatchObject({ success: false, reason: "network" });
    expect(outcome.message).toMatch(/conectar ao servidor/i);
  });

  describe("falha depois do login (a confirmação não responde)", () => {
    beforeEach(() => {
      vi.useFakeTimers();
    });

    it("um 503 transitório em /auth/me é repetido e o login se confirma", async () => {
      let logged = false;
      let meAfterLogin = 0;
      installFetch({
        "GET /api/auth/me": () => {
          if (!logged) return noSession();
          meAfterLogin++;
          return meAfterLogin === 1
            ? jsonResponse({ message: "boot" }, 503)
            : sessionOk();
        },
        "POST /api/auth": () => {
          logged = true;
          return loginAccepted();
        },
      });
      const hook = renderHook(() => useAuth(), { wrapper });
      await act(async () => {
        await vi.advanceTimersByTimeAsync(0);
      });
      expect(hook.result.current.isLoading).toBe(false);

      let outcome: LoginResult | undefined;
      await act(async () => {
        const pending = hook.result.current.login("gestor", "senha-fake");
        await vi.advanceTimersByTimeAsync(600); // 1ª espera (500 ms)
        outcome = await pending;
      });

      expect(outcome).toEqual({ success: true });
      expect(hook.result.current.isAuthenticated).toBe(true);
      expect(meAfterLogin).toBe(2);
    });

    it("backend fora do ar logo depois do login: 'unavailable', sem autenticar e sem /auth/logout", async () => {
      let logged = false;
      installFetch({
        "GET /api/auth/me": () =>
          logged ? jsonResponse({ message: "down" }, 503) : noSession(),
        "POST /api/auth": () => {
          logged = true;
          return loginAccepted();
        },
        "POST /api/auth/logout": () => jsonResponse({}),
      });
      const hook = renderHook(() => useAuth(), { wrapper });
      await act(async () => {
        await vi.advanceTimersByTimeAsync(0);
      });

      let outcome: LoginResult | undefined;
      await act(async () => {
        const pending = hook.result.current.login("gestor", "senha-fake");
        await vi.advanceTimersByTimeAsync(5000);
        outcome = await pending;
      });

      expect(outcome).toMatchObject({ success: false, reason: "unavailable" });
      expect(outcome?.message).toMatch(/confirmar sua sessão/i);
      expect(hook.result.current.isAuthenticated).toBe(false);
      expect(hook.result.current.isLoading).toBe(false);
      expect(calls("POST /api/auth/logout")).toBe(0);
      // 1 inicial + 1 tentativa + 2 repetições (500 ms e 1500 ms).
      expect(calls("GET /api/auth/me")).toBe(4);
    });

    it("falha de rede em /auth/me depois do login: 'unavailable' (nunca sucesso)", async () => {
      let logged = false;
      installFetch({
        "GET /api/auth/me": () =>
          logged ? new TypeError("Failed to fetch") : noSession(),
        "POST /api/auth": () => {
          logged = true;
          return loginAccepted();
        },
      });
      const hook = renderHook(() => useAuth(), { wrapper });
      await act(async () => {
        await vi.advanceTimersByTimeAsync(0);
      });

      let outcome: LoginResult | undefined;
      await act(async () => {
        const pending = hook.result.current.login("gestor", "senha-fake");
        await vi.advanceTimersByTimeAsync(5000);
        outcome = await pending;
      });

      expect(outcome).toMatchObject({ success: false, reason: "unavailable" });
      expect(hook.result.current.isAuthenticated).toBe(false);
    });
  });

  it("conta com senha temporária: sucesso confirmado com mustChangePassword", async () => {
    let logged = false;
    installFetch({
      "GET /api/auth/me": () =>
        logged ? jsonResponse(temporary) : noSession(),
      "POST /api/auth": () => {
        logged = true;
        return jsonResponse(temporary);
      },
    });
    const hook = await mountOnLogin();

    const outcome = await doLogin(hook, "senha-temporaria");

    expect(outcome).toEqual({ success: true, mustChangePassword: true });
    expect(hook.result.current.isAuthenticated).toBe(true);
    expect(hook.result.current.mustChangePassword).toBe(true);
  });

  it("uma consulta /auth/me iniciada ANTES do login não é reaproveitada para confirmá-lo", async () => {
    // Cenário real: cold start do backend; a carga inicial da tela de login ainda aguarda
    // /auth/me (que vai responder "sem sessão") quando o usuário já enviou o formulário.
    let releaseStale: (r: Response) => void = () => {};
    const stale = new Promise<Response>((resolve) => {
      releaseStale = resolve;
    });
    let logged = false;
    installFetch({
      "GET /api/auth/me": [
        () => stale, // consulta antiga, ainda pendente
        () => (logged ? sessionOk() : noSession()), // consulta nova (a de confirmação)
      ],
      "POST /api/auth": () => {
        logged = true;
        return loginAccepted();
      },
    });
    try {
      const hook = renderHook(() => useAuth(), { wrapper });
      await waitFor(() => expect(calls("GET /api/auth/me")).toBe(1));

      const outcome = await doLogin(hook);
      expect(outcome).toEqual({ success: true });
      expect(hook.result.current.isAuthenticated).toBe(true);

      // A resposta atrasada ("sem sessão") chega depois e NÃO pode desfazer o login.
      await act(async () => {
        releaseStale(jsonResponse(null));
      });
      expect(hook.result.current.isAuthenticated).toBe(true);
      expect(calls("GET /api/auth/me")).toBe(2);
    } finally {
      // Não deixa a consulta pendente vazar para os próximos testes se uma asserção falhar.
      releaseStale(jsonResponse(null));
    }
  });
});

describe("sessão ao carregar e ao longo do uso", () => {
  it("reload com sessão válida: autentica sem chamar refresh", async () => {
    currentPathname = "/dashboard";
    installFetch({ "GET /api/auth/me": sessionOk });
    const hook = renderHook(() => useAuth(), { wrapper });
    await waitFor(() => expect(hook.result.current.isLoading).toBe(false));

    expect(hook.result.current.isAuthenticated).toBe(true);
    expect(
      fetchMock.mock.calls.some(([u]) => String(u).includes("refresh")),
    ).toBe(false);
  });

  it("reload sem sessão em página protegida: tenta refresh uma vez e fica deslogado", async () => {
    currentPathname = "/dashboard";
    installFetch({
      "GET /api/auth/me": noSession,
      "POST /api/auth/refresh": () =>
        jsonResponse({ message: "inválido" }, 401),
    });
    const hook = renderHook(() => useAuth(), { wrapper });
    await waitFor(() => expect(hook.result.current.isLoading).toBe(false));

    expect(hook.result.current.isAuthenticated).toBe(false);
    expect(calls("POST /api/auth/refresh")).toBe(1);
  });

  it("access token expirado mas refresh válido: a sessão é recuperada", async () => {
    currentPathname = "/dashboard";
    installFetch({
      "GET /api/auth/me": () => jsonResponse({ message: "expirado" }, 401),
      "POST /api/auth/refresh": sessionOk,
    });
    const hook = renderHook(() => useAuth(), { wrapper });
    await waitFor(() => expect(hook.result.current.isLoading).toBe(false));

    expect(hook.result.current.isAuthenticated).toBe(true);
    expect(calls("POST /api/auth/refresh")).toBe(1);
  });

  it("sessão expirada durante o uso: a rechecagem (troca de rota) derruba o estado local", async () => {
    currentPathname = "/dashboard";
    let expired = false;
    installFetch({
      "GET /api/auth/me": () =>
        expired ? jsonResponse({ message: "expirado" }, 401) : sessionOk(),
      "POST /api/auth/refresh": () =>
        jsonResponse({ message: "inválido" }, 401),
    });
    const hook = renderHook(() => useAuth(), { wrapper });
    await waitFor(() => expect(hook.result.current.isAuthenticated).toBe(true));

    expired = true;
    currentPathname = "/comercio/compras";
    hook.rerender();
    await waitFor(() =>
      expect(hook.result.current.isAuthenticated).toBe(false),
    );
    expect(hook.result.current.userName).toBe("");
  });
});

describe("AuthProvider + AuthGuard: sem redirecionamento infinito", () => {
  function mountGuard() {
    return render(
      <AuthProvider>
        <AuthGuard>
          <div>conteudo-protegido</div>
        </AuthGuard>
      </AuthProvider>,
    );
  }

  it("sem sessão em página protegida: redireciona UMA vez para /login e não mostra conteúdo", async () => {
    currentPathname = "/dashboard";
    installFetch({
      "GET /api/auth/me": noSession,
      "POST /api/auth/refresh": () => jsonResponse({}, 401),
    });
    mountGuard();

    await waitFor(() => expect(routerMock.push).toHaveBeenCalledWith("/login"));
    await act(async () => {
      await new Promise((r) => setTimeout(r, 30));
    });
    expect(routerMock.push).toHaveBeenCalledTimes(1);
    expect(routerMock.replace).not.toHaveBeenCalled();
    expect(screen.queryByText("conteudo-protegido")).toBeNull();
  });

  it("na página de login sem sessão: nenhum redirecionamento", async () => {
    currentPathname = "/login";
    installFetch({ "GET /api/auth/me": noSession });
    mountGuard();

    await screen.findByText("conteudo-protegido");
    await act(async () => {
      await new Promise((r) => setTimeout(r, 30));
    });
    expect(routerMock.push).not.toHaveBeenCalled();
    expect(routerMock.replace).not.toHaveBeenCalled();
  });

  it("autenticado em /login: vai para / uma única vez", async () => {
    currentPathname = "/login";
    installFetch({ "GET /api/auth/me": sessionOk });
    mountGuard();

    await waitFor(() => expect(routerMock.push).toHaveBeenCalledWith("/"));
    await act(async () => {
      await new Promise((r) => setTimeout(r, 30));
    });
    expect(routerMock.push).toHaveBeenCalledTimes(1);
  });

  it("senha temporária fora de /trocar-senha: um único replace para /trocar-senha, sem /login", async () => {
    currentPathname = "/dashboard";
    installFetch({ "GET /api/auth/me": () => jsonResponse(temporary) });
    mountGuard();

    await waitFor(() =>
      expect(routerMock.replace).toHaveBeenCalledWith("/trocar-senha"),
    );
    await act(async () => {
      await new Promise((r) => setTimeout(r, 30));
    });
    expect(routerMock.replace).toHaveBeenCalledTimes(1);
    expect(routerMock.push).not.toHaveBeenCalled();
    expect(screen.queryByText("conteudo-protegido")).toBeNull();
  });

  it("sessão conhecida + backend indisponível numa rechecagem: NÃO redireciona para /login", async () => {
    currentPathname = "/dashboard";
    let down = false;
    installFetch({
      "GET /api/auth/me": () =>
        down ? jsonResponse({ message: "down" }, 503) : sessionOk(),
    });
    const view = mountGuard();
    await screen.findByText("conteudo-protegido");

    vi.useFakeTimers();
    down = true;
    currentPathname = "/comercio/compras";
    view.rerender(
      <AuthProvider>
        <AuthGuard>
          <div>conteudo-protegido</div>
        </AuthGuard>
      </AuthProvider>,
    );
    await act(async () => {
      await vi.advanceTimersByTimeAsync(20_000); // esgota 2 s + 5 s + 10 s
    });

    expect(routerMock.push).not.toHaveBeenCalledWith("/login");
    expect(screen.getByText("conteudo-protegido")).toBeTruthy();
  });
});

describe("P-05 — logout e novo login com checagens pendentes", () => {
  /** Resposta que o teste libera quando quiser (a requisição ficou "em voo"). */
  function deferred() {
    let resolve!: (response: Response) => void;
    const promise = new Promise<Response>((r) => {
      resolve = r;
    });
    return { promise, resolve };
  }

  it("uma checagem /auth/me iniciada antes do logout NÃO reautentica o usuário que saiu", async () => {
    currentPathname = "/dashboard";
    const late = deferred();
    installFetch({
      "GET /api/auth/me": () => late.promise,
      "POST /api/auth/logout": () => new Response(null, { status: 204 }),
    });
    const hook = renderHook(() => useAuth(), { wrapper });
    await waitFor(() => expect(calls("GET /api/auth/me")).toBe(1));

    await act(async () => {
      await hook.result.current.logout();
    });
    // A resposta "autenticado" que já estava a caminho chega só agora.
    await act(async () => {
      late.resolve(sessionOk());
      await new Promise((r) => setTimeout(r, 0));
    });

    expect(hook.result.current.isAuthenticated).toBe(false);
    expect(hook.result.current.username).toBe("");
    expect(routerMock.push).toHaveBeenCalledWith("/login");
  });

  it("novo login (outro usuário) não é sobrescrito pela resposta tardia da sessão anterior", async () => {
    currentPathname = "/login";
    const stale = deferred();
    const outro = { ...manager, username: "outro", name: "Outro Fake" };
    installFetch({
      "GET /api/auth/me": [() => stale.promise, () => jsonResponse(outro)],
      "POST /api/auth": () => jsonResponse(outro),
    });
    const hook = renderHook(() => useAuth(), { wrapper });
    await waitFor(() => expect(calls("GET /api/auth/me")).toBe(1));

    const result = await doLogin({ result: hook.result } as never);
    expect(result.success).toBe(true);
    expect(hook.result.current.username).toBe("outro");

    await act(async () => {
      stale.resolve(sessionOk()); // usuário "gestor", da sessão anterior
      await new Promise((r) => setTimeout(r, 0));
    });
    expect(hook.result.current.username).toBe("outro");
    expect(hook.result.current.isAuthenticated).toBe(true);
  });
});
