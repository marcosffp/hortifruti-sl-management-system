/**
 * P-05 — logout (ou novo login) com requisições em andamento.
 *
 * O `fetch` aqui é CONTROLADO: cada chamada fica pendente até o teste resolvê-la. Há dois modos:
 * - "respeita o sinal": como o navegador, rejeita com AbortError quando a requisição é cancelada;
 * - "ignora o sinal": simula a resposta que já estava a caminho (ou um mock que não observa o
 *   cancelamento) e chega DEPOIS do logout. É o caso em que só a guarda de época protege.
 * Nada fala com o backend real.
 */
import { beforeEach, describe, expect, it, vi } from "vitest";
import { jsonResponse } from "@/test/http";
import { isAbortError } from "@/utils/common/httpError";

const API = "/api";
const user = {
  id: 1,
  username: "gestor",
  name: "Gestor",
  roles: ["MANAGER"],
  environment: "LOCAL",
  mustChangePassword: false,
};

interface Call {
  method: string;
  url: string;
  signal?: AbortSignal | null;
  resolve: (response: Response) => void;
}
let calls: Call[];
let honorSignal: boolean;
let location: { href: string; pathname: string };

let apiFetch: typeof import("./apiClient").apiFetch;
let authService: typeof import("@/services/user/authService").authService;

const pending = (method: string, url: string) =>
  calls.filter((c) => c.method === method && c.url === url);
const started = (method: string, url: string) => pending(method, url).length;

beforeEach(async () => {
  calls = [];
  honorSignal = true;
  location = { href: "http://localhost/dashboard", pathname: "/dashboard" };
  vi.stubGlobal("location", location);
  vi.spyOn(console, "error").mockImplementation(() => {});
  vi.stubGlobal(
    "fetch",
    vi.fn(
      (input: RequestInfo | URL, init?: RequestInit) =>
        new Promise<Response>((resolve, reject) => {
          const call: Call = {
            method: (init?.method ?? "GET").toUpperCase(),
            url: String(input),
            signal: init?.signal,
            resolve,
          };
          calls.push(call);
          if (init?.signal) {
            init.signal.addEventListener("abort", () => {
              if (honorSignal) reject(init.signal?.reason);
            });
          }
        }),
    ),
  );
  vi.resetModules();
  ({ apiFetch } = await import("./apiClient"));
  ({ authService } = await import("@/services/user/authService"));
});

/** Deixa as promessas encadeadas andarem. */
const flush = () => new Promise((r) => setTimeout(r, 0));

const settle = <T>(promise: Promise<T>) =>
  promise.then(
    (value) => ({ ok: true as const, value }),
    (error: unknown) => ({ ok: false as const, error }),
  );

describe("logout com requisição em andamento", () => {
  it("1. GET pendente é cancelado no logout; sem refresh e sem repetição", async () => {
    const request = settle(apiFetch(`${API}/clients`));
    await flush();
    expect(started("GET", `${API}/clients`)).toBe(1);

    const logout = authService.logout();
    await flush();
    pending("POST", `${API}/auth/logout`)[0].resolve(
      new Response(null, { status: 204 }),
    );
    await logout;

    const outcome = await request;
    expect(outcome.ok).toBe(false);
    expect(!outcome.ok && isAbortError(outcome.error)).toBe(true);
    expect(started("GET", `${API}/clients`)).toBe(1);
    expect(started("POST", `${API}/auth/refresh`)).toBe(0);
    expect(location.href).toBe("/");
  });

  it("escrita pendente no logout é cancelada e NUNCA repetida", async () => {
    const write = settle(
      apiFetch(`${API}/notifications`, { method: "POST", body: "{}" }),
    );
    await flush();

    const logout = authService.logout();
    await flush();
    pending("POST", `${API}/auth/logout`)[0].resolve(
      new Response(null, { status: 204 }),
    );
    await logout;

    expect((await write).ok).toBe(false);
    expect(started("POST", `${API}/notifications`)).toBe(1);
    expect(started("POST", `${API}/auth/refresh`)).toBe(0);
  });

  it("2. logout durante um refresh: o refresh é cancelado e não autentica", async () => {
    const refresh = authService.refresh();
    await flush();
    expect(started("POST", `${API}/auth/refresh`)).toBe(1);

    const logout = authService.logout();
    await flush();
    pending("POST", `${API}/auth/logout`)[0].resolve(
      new Response(null, { status: 204 }),
    );
    await logout;

    expect((await refresh).status).not.toBe("authenticated");
    expect(pending("POST", `${API}/auth/refresh`)[0].signal?.aborted).toBe(
      true,
    );
  });

  it("2b. refresh cuja resposta 200 chega DEPOIS do logout (sinal ignorado) não autentica", async () => {
    honorSignal = false;
    const refresh = authService.refresh();
    await flush();

    const logout = authService.logout();
    await flush();
    pending("POST", `${API}/auth/logout`)[0].resolve(
      new Response(null, { status: 204 }),
    );
    await logout;

    pending("POST", `${API}/auth/refresh`)[0].resolve(jsonResponse(user));
    expect(await refresh).toEqual({ status: "unauthenticated" });
  });

  it("3. requisição antiga que termina depois do logout não entrega dados", async () => {
    honorSignal = false;
    const request = settle(apiFetch(`${API}/clients`));
    await flush();

    const logout = authService.logout();
    await flush();
    pending("POST", `${API}/auth/logout`)[0].resolve(
      new Response(null, { status: 204 }),
    );
    await logout;

    pending("GET", `${API}/clients`)[0].resolve(jsonResponse([{ id: 99 }]));
    const outcome = await request;
    expect(outcome.ok).toBe(false);
    expect(!outcome.ok && isAbortError(outcome.error)).toBe(true);
  });

  it("4. 401 que chega depois do logout não dispara refresh nem redireciona", async () => {
    honorSignal = false;
    const request = settle(apiFetch(`${API}/clients`));
    await flush();

    const logout = authService.logout();
    await flush();
    pending("POST", `${API}/auth/logout`)[0].resolve(
      new Response(null, { status: 204 }),
    );
    await logout;
    location.href = "http://localhost/depois-do-logout";

    pending("GET", `${API}/clients`)[0].resolve(jsonResponse({}, 401));
    expect((await request).ok).toBe(false);
    expect(started("POST", `${API}/auth/refresh`)).toBe(0);
    expect(location.href).toBe("http://localhost/depois-do-logout");
  });

  it("5. refresh iniciado pela requisição antes do logout não a repete nem reautentica", async () => {
    honorSignal = false;
    const request = settle(apiFetch(`${API}/clients`));
    await flush();
    pending("GET", `${API}/clients`)[0].resolve(jsonResponse({}, 401));
    await flush();
    expect(started("POST", `${API}/auth/refresh`)).toBe(1); // 401 -> refresh em andamento

    const logout = authService.logout();
    await flush();
    pending("POST", `${API}/auth/logout`)[0].resolve(
      new Response(null, { status: 204 }),
    );
    await logout;

    pending("POST", `${API}/auth/refresh`)[0].resolve(jsonResponse(user));
    const outcome = await request;
    expect(outcome.ok).toBe(false);
    // A requisição original NÃO é repetida com a sessão "renovada" depois do logout.
    expect(started("GET", `${API}/clients`)).toBe(1);
    expect(started("POST", `${API}/auth/refresh`)).toBe(1);
  });

  it("6. consulta /auth/me antiga não devolve usuário depois do logout", async () => {
    honorSignal = false;
    const me = authService.me();
    await flush();

    const logout = authService.logout();
    await flush();
    pending("POST", `${API}/auth/logout`)[0].resolve(
      new Response(null, { status: 204 }),
    );
    await logout;

    pending("GET", `${API}/auth/me`)[0].resolve(jsonResponse(user));
    expect(await me).toEqual({ status: "unauthenticated" });
  });

  it("7. duas requisições terminando em ordens diferentes: nenhuma sobrevive nem gera refresh", async () => {
    honorSignal = false;
    const a = settle(apiFetch(`${API}/a`));
    const b = settle(apiFetch(`${API}/b`));
    await flush();

    const logout = authService.logout();
    await flush();
    pending("POST", `${API}/auth/logout`)[0].resolve(
      new Response(null, { status: 204 }),
    );
    await logout;

    // B responde 401 primeiro; A responde 200 depois.
    pending("GET", `${API}/b`)[0].resolve(jsonResponse({}, 401));
    pending("GET", `${API}/a`)[0].resolve(jsonResponse({ ok: true }));
    expect((await a).ok).toBe(false);
    expect((await b).ok).toBe(false);
    expect(started("POST", `${API}/auth/refresh`)).toBe(0);
  });

  it("depois do logout e de um novo login, requisições NOVAS funcionam normalmente", async () => {
    const logout = authService.logout();
    await flush();
    pending("POST", `${API}/auth/logout`)[0].resolve(
      new Response(null, { status: 204 }),
    );
    await logout;

    const login = authService.login({ username: "gestor", password: "x" });
    await flush();
    pending("POST", `${API}/auth`)[0].resolve(jsonResponse(user));
    await login;

    const next = apiFetch(`${API}/clients`);
    await flush();
    pending("GET", `${API}/clients`)[0].resolve(jsonResponse([{ id: 1 }]));
    expect((await next).status).toBe(200);
  });
});

describe("novo login com resposta da sessão anterior pendente", () => {
  it("8. requisição da sessão anterior é cancelada pelo login", async () => {
    const old = settle(apiFetch(`${API}/clients`));
    await flush();

    const login = authService.login({ username: "outro", password: "x" });
    await flush();
    pending("POST", `${API}/auth`)[0].resolve(jsonResponse(user));
    await login;

    const outcome = await old;
    expect(outcome.ok).toBe(false);
    expect(!outcome.ok && isAbortError(outcome.error)).toBe(true);
  });

  it("8b. resposta antiga que chega depois do login é descartada, mesmo sem cancelamento", async () => {
    honorSignal = false;
    const old = settle(apiFetch(`${API}/clients`));
    await flush();

    const login = authService.login({ username: "outro", password: "x" });
    await flush();
    pending("POST", `${API}/auth`)[0].resolve(jsonResponse(user));
    await login;

    pending("GET", `${API}/clients`)[0].resolve(
      jsonResponse([{ dono: "anterior" }]),
    );
    expect((await old).ok).toBe(false);
  });

  it("8c. o refresh da sessão anterior não é reaproveitado pelo novo (nada de promessa compartilhada)", async () => {
    honorSignal = false;
    const oldRefresh = authService.refresh();
    await flush();
    expect(started("POST", `${API}/auth/refresh`)).toBe(1);

    const login = authService.login({ username: "outro", password: "x" });
    await flush();
    pending("POST", `${API}/auth`)[0].resolve(jsonResponse(user));
    await login;

    const newRefresh = authService.refresh();
    await flush();
    expect(started("POST", `${API}/auth/refresh`)).toBe(2);

    pending("POST", `${API}/auth/refresh`)[0].resolve(jsonResponse(user));
    pending("POST", `${API}/auth/refresh`)[1].resolve(jsonResponse(user));
    expect(await oldRefresh).toEqual({ status: "unauthenticated" });
    expect((await newRefresh).status).toBe("authenticated");
  });

  it("8d. /auth/me compartilhado da sessão anterior não é reaproveitado depois do login", async () => {
    honorSignal = false;
    const oldMe = authService.me();
    await flush();

    const login = authService.login({ username: "outro", password: "x" });
    await flush();
    pending("POST", `${API}/auth`)[0].resolve(jsonResponse(user));
    await login;

    const newMe = authService.me();
    await flush();
    expect(started("GET", `${API}/auth/me`)).toBe(2);
    pending("GET", `${API}/auth/me`)[0].resolve(jsonResponse(user));
    pending("GET", `${API}/auth/me`)[1].resolve(
      jsonResponse({ ...user, username: "outro" }),
    );
    expect(await oldMe).toEqual({ status: "unauthenticated" });
    expect(await newMe).toMatchObject({
      status: "authenticated",
      user: { username: "outro" },
    });
  });
});
