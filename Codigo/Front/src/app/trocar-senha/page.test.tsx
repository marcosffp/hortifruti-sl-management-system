import {
  act,
  fireEvent,
  render,
  screen,
  waitFor,
} from "@testing-library/react";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { AuthProvider } from "@/contexts/AuthContext";
import { jsonResponse } from "@/test/http";
import TrocarSenhaPage from "./page";

const routerMock = { push: vi.fn(), replace: vi.fn(), refresh: vi.fn() };
vi.mock("next/navigation", () => ({
  useRouter: () => routerMock,
  usePathname: () => "/trocar-senha",
}));

const toastSuccess = vi.fn();
vi.mock("@/utils/common/toastUtils", () => ({
  showSuccess: (...args: unknown[]) => toastSuccess(...args),
  showError: vi.fn(),
}));

const temporaryAdmin = {
  id: 1,
  username: "admin",
  name: "Admin",
  roles: ["MANAGER"],
  environment: "PROD",
  mustChangePassword: true,
};

type Handler = () => Response | Error | Promise<Response | Error>;
let handlers: Record<string, Handler>;
let fetchMock: ReturnType<typeof vi.fn>;

function installFetch(table: Record<string, Handler>) {
  handlers = table;
  fetchMock = vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
    const key = `${init?.method ?? "GET"} ${String(input)}`;
    const handler = handlers[key];
    if (!handler) throw new Error(`Chamada inesperada: ${key}`);
    const reply = await handler();
    if (reply instanceof Error) throw reply;
    return reply;
  });
  vi.stubGlobal("fetch", fetchMock);
}

function putCalls() {
  return fetchMock.mock.calls.filter(
    ([url, init]) =>
      String(url) === "/api/users" && (init as RequestInit)?.method === "PUT",
  );
}

async function renderPage() {
  render(
    <AuthProvider>
      <TrocarSenhaPage />
    </AuthProvider>,
  );
  return screen.findByLabelText("Nova senha");
}

function fill(password: string, confirmation = password) {
  fireEvent.change(screen.getByLabelText("Nova senha"), {
    target: { value: password },
  });
  fireEvent.change(screen.getByLabelText("Confirmar nova senha"), {
    target: { value: confirmation },
  });
}

const submit = () =>
  fireEvent.click(screen.getByRole("button", { name: /salvar nova senha/i }));

beforeEach(() => {
  vi.spyOn(console, "error").mockImplementation(() => {});
  vi.stubGlobal("location", {
    href: "http://localhost/trocar-senha",
    pathname: "/trocar-senha",
  });
});

describe("/trocar-senha — acesso à tela", () => {
  it("conta com senha temporária vê o formulário e não é redirecionada", async () => {
    installFetch({ "GET /api/auth/me": () => jsonResponse(temporaryAdmin) });

    await renderPage();

    expect(
      screen.getByRole("heading", { name: /troque sua senha/i }),
    ).toBeInTheDocument();
    expect(routerMock.replace).not.toHaveBeenCalled();
  });

  it("sem sessão: vai para /login", async () => {
    installFetch({
      "GET /api/auth/me": () => jsonResponse(null),
      "POST /api/auth/refresh": () => jsonResponse({}, 401),
    });
    render(
      <AuthProvider>
        <TrocarSenhaPage />
      </AuthProvider>,
    );

    await waitFor(() =>
      expect(routerMock.replace).toHaveBeenCalledWith("/login"),
    );
    expect(screen.queryByLabelText("Nova senha")).toBeNull();
  });

  it("conta SEM senha temporária não precisa da tela: volta para /", async () => {
    installFetch({
      "GET /api/auth/me": () =>
        jsonResponse({ ...temporaryAdmin, mustChangePassword: false }),
    });
    render(
      <AuthProvider>
        <TrocarSenhaPage />
      </AuthProvider>,
    );

    await waitFor(() => expect(routerMock.replace).toHaveBeenCalledWith("/"));
    expect(screen.queryByLabelText("Nova senha")).toBeNull();
  });
});

describe("/trocar-senha — validação local (sem ir ao servidor)", () => {
  it.each([
    ["curta", "curta", /entre 8 e 20/i],
    ["a".repeat(21), "a".repeat(21), /entre 8 e 20/i],
    ["   curta  ", "   curta  ", /entre 8 e 20/i],
    ["senha-valida-1", "senha-diferente", /confirmação/i],
  ])("rejeita %j", async (password, confirmation, message) => {
    installFetch({ "GET /api/auth/me": () => jsonResponse(temporaryAdmin) });
    await renderPage();

    fill(password, confirmation);
    submit();

    expect(await screen.findByRole("alert")).toHaveTextContent(message);
    expect(putCalls()).toHaveLength(0);
  });
});

describe("/trocar-senha — envio", () => {
  it("sucesso: PUT /users com { username, password } e volta ao login (sessões derrubadas)", async () => {
    installFetch({
      "GET /api/auth/me": () => jsonResponse(temporaryAdmin),
      "PUT /api/users": () =>
        jsonResponse({
          id: 1,
          username: "admin",
          position: "Admin",
          role: "MANAGER",
        }),
    });
    await renderPage();

    fill("nova-senha-123");
    await act(async () => {
      submit();
    });

    await waitFor(() =>
      expect(routerMock.replace).toHaveBeenCalledWith("/login?senhaAlterada=1"),
    );
    const [call] = putCalls();
    expect(JSON.parse((call[1] as RequestInit).body as string)).toEqual({
      username: "admin",
      password: "nova-senha-123",
    });
    expect((call[1] as RequestInit).credentials).toBe("include");
    expect(toastSuccess).toHaveBeenCalled();
    // O efeito da tela não pode sobrescrever o redirecionamento com um /login "limpo".
    expect(routerMock.replace).not.toHaveBeenCalledWith("/login");
  });

  it("envia a senha sem espaços nas pontas (o backend também faz trim)", async () => {
    installFetch({
      "GET /api/auth/me": () => jsonResponse(temporaryAdmin),
      "PUT /api/users": () => jsonResponse({}),
    });
    await renderPage();

    fill("  nova-senha-123  ");
    await act(async () => {
      submit();
    });

    await waitFor(() => expect(putCalls()).toHaveLength(1));
    expect(
      JSON.parse((putCalls()[0][1] as RequestInit).body as string).password,
    ).toBe("nova-senha-123");
  });

  it("senha NUNCA vai para storage, URL ou console", async () => {
    const setItem = vi.spyOn(Storage.prototype, "setItem");
    installFetch({
      "GET /api/auth/me": () => jsonResponse(temporaryAdmin),
      "PUT /api/users": () => jsonResponse({}),
    });
    await renderPage();

    fill("nova-senha-123");
    await act(async () => {
      submit();
    });
    await waitFor(() => expect(putCalls()).toHaveLength(1));

    expect(setItem).not.toHaveBeenCalled();
    expect(String(putCalls()[0][0])).not.toContain("nova-senha-123");
  });

  it("backend rejeita (400): mostra a mensagem, mantém a sessão e permite tentar de novo", async () => {
    installFetch({
      "GET /api/auth/me": () => jsonResponse(temporaryAdmin),
      "PUT /api/users": () =>
        jsonResponse(
          {
            error: "Erro de validação",
            message: "A senha deve ter entre 8 e 20 caracteres",
          },
          400,
        ),
    });
    await renderPage();

    fill("12345678");
    await act(async () => {
      submit();
    });

    expect(await screen.findByRole("alert")).toHaveTextContent(
      "A senha deve ter entre 8 e 20 caracteres",
    );
    expect(routerMock.replace).not.toHaveBeenCalled();
    expect(screen.getByLabelText("Nova senha")).not.toBeDisabled();
    expect(
      screen.getByRole("button", { name: /salvar nova senha/i }),
    ).not.toBeDisabled();
  });

  it("403 sem mensagem do backend: explica a falta de permissão", async () => {
    installFetch({
      "GET /api/auth/me": () => jsonResponse(temporaryAdmin),
      "PUT /api/users": () => new Response(null, { status: 403 }),
    });
    await renderPage();

    fill("nova-senha-123");
    await act(async () => {
      submit();
    });

    expect(await screen.findByRole("alert")).toHaveTextContent(
      /não tem permissão/i,
    );
    expect(routerMock.replace).not.toHaveBeenCalled();
  });

  it("403 do backend ao tentar trocar senha de outra conta: mostra a mensagem recebida", async () => {
    installFetch({
      "GET /api/auth/me": () => jsonResponse(temporaryAdmin),
      "PUT /api/users": () =>
        jsonResponse(
          {
            error: "Acesso Negado",
            message: "Você não tem permissão para acessar este recurso.",
          },
          403,
        ),
    });
    await renderPage();

    fill("nova-senha-123");
    await act(async () => {
      submit();
    });

    expect(await screen.findByRole("alert")).toHaveTextContent(
      "Você não tem permissão para acessar este recurso.",
    );
    expect(routerMock.replace).not.toHaveBeenCalled();
  });

  it("falha de rede: mensagem de conexão (não é erro de senha nem sessão expirada)", async () => {
    installFetch({
      "GET /api/auth/me": () => jsonResponse(temporaryAdmin),
      "PUT /api/users": () => new TypeError("Failed to fetch"),
    });
    await renderPage();

    fill("nova-senha-123");
    await act(async () => {
      submit();
    });

    const alert = await screen.findByRole("alert");
    // Troca de senha sem resposta: a senha pode ter mudado; a mensagem pede verificação.
    expect(alert).toHaveTextContent(/confirmar se a opera/i);
    expect(routerMock.replace).not.toHaveBeenCalled();
  });

  it("não envia duas vezes em cliques repetidos", async () => {
    let release!: () => void;
    installFetch({
      "GET /api/auth/me": () => jsonResponse(temporaryAdmin),
      "PUT /api/users": () =>
        new Promise<Response>((resolve) => {
          release = () => resolve(jsonResponse({}));
        }),
    });
    await renderPage();

    fill("nova-senha-123");
    await act(async () => {
      submit();
    });
    await act(async () => {
      fireEvent.submit(
        screen.getByLabelText("Nova senha").closest("form") as HTMLFormElement,
      );
    });

    expect(putCalls()).toHaveLength(1);
    await act(async () => {
      release();
    });
  });
});
