import { render, screen, waitFor } from "@testing-library/react";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { AuthProvider } from "@/contexts/AuthContext";
import { jsonResponse } from "@/test/http";
import AuthGuard from "./AuthGuard";

const routerMock = { push: vi.fn(), replace: vi.fn(), refresh: vi.fn() };
let pathname = "/dashboard";
vi.mock("next/navigation", () => ({
  useRouter: () => routerMock,
  usePathname: () => pathname,
}));

const user = {
  id: 1,
  username: "gestor",
  name: "Gestor",
  roles: ["MANAGER"],
  environment: "LOCAL",
};

function stubSession(me: unknown, refreshStatus = 401) {
  vi.stubGlobal(
    "fetch",
    vi.fn(async (input: RequestInfo | URL) => {
      if (String(input) === "/api/auth/me") return jsonResponse(me);
      if (String(input) === "/api/auth/refresh")
        return jsonResponse({}, refreshStatus);
      throw new Error(`Chamada inesperada: ${String(input)}`);
    }),
  );
}

function renderGuard() {
  return render(
    <AuthProvider>
      <AuthGuard>
        <p>conteúdo protegido</p>
      </AuthGuard>
    </AuthProvider>,
  );
}

beforeEach(() => {
  pathname = "/dashboard";
});

describe("AuthGuard", () => {
  it("sessão normal: mostra o conteúdo", async () => {
    stubSession({ ...user, mustChangePassword: false });
    renderGuard();

    expect(await screen.findByText("conteúdo protegido")).toBeInTheDocument();
    expect(routerMock.replace).not.toHaveBeenCalled();
    expect(routerMock.push).not.toHaveBeenCalled();
  });

  it("senha temporária pendente: NÃO mostra o conteúdo e leva a /trocar-senha", async () => {
    stubSession({ ...user, mustChangePassword: true });
    renderGuard();

    await waitFor(() =>
      expect(routerMock.replace).toHaveBeenCalledWith("/trocar-senha"),
    );
    expect(screen.queryByText("conteúdo protegido")).toBeNull();
  });

  it("recarregar a página (nova montagem) não contorna a exigência", async () => {
    stubSession({ ...user, mustChangePassword: true });
    const first = renderGuard();
    await waitFor(() => expect(routerMock.replace).toHaveBeenCalledTimes(1));
    first.unmount();

    renderGuard();

    await waitFor(() => expect(routerMock.replace).toHaveBeenCalledTimes(2));
    expect(screen.queryByText("conteúdo protegido")).toBeNull();
  });

  it("sem sessão: vai para /login (comportamento da Etapa 0 preservado)", async () => {
    stubSession(null);
    renderGuard();

    await waitFor(() => expect(routerMock.push).toHaveBeenCalledWith("/login"));
    expect(screen.queryByText("conteúdo protegido")).toBeNull();
  });
});
