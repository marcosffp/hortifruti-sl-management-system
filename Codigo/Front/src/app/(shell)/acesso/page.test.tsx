/**
 * Tela de acesso (FRONT-014): lista só dados reais; falha de consulta aparece como ERRO, não como
 * "Nenhum usuário cadastrado" nem como totais zerados.
 */
import {
  fireEvent,
  render,
  screen,
  waitFor,
  within,
} from "@testing-library/react";
import { beforeEach, describe, expect, it, vi } from "vitest";
import AcessoPage from "./page";

const getFormattedUsers = vi.fn();
const showError = vi.fn();

vi.mock("@/services/user/userAdminService", () => ({
  userAdminService: {
    getFormattedUsers: (...a: unknown[]) => getFormattedUsers(...a),
    deleteUser: vi.fn(),
  },
}));
vi.mock("@/components/auth/RoleGuard", () => ({
  default: ({ children }: { children: React.ReactNode }) => <>{children}</>,
}));
vi.mock("@/components/acesso/DispositivosVinculados", () => ({
  default: () => <div data-testid="dispositivos" />,
}));
vi.mock("@/utils/common/toastUtils", () => ({
  showError: (...a: unknown[]) => showError(...a),
  showSuccess: vi.fn(),
}));

const users = [
  { id: 1, nome: "ana", cargo: "Caixa", perfil: "Funcionário" },
  { id: 2, nome: "bia", cargo: "Dona", perfil: "Gestor" },
  { id: 3, nome: "caio", cargo: "Estoque", perfil: "Funcionário" },
];

beforeEach(() => {
  getFormattedUsers.mockReset();
  showError.mockReset();
  vi.spyOn(console, "error").mockImplementation(() => {});
});

function card(title: string) {
  return screen.getByRole("heading", { name: title }).closest("div")
    ?.parentElement as HTMLElement;
}

describe("tela de acesso", () => {
  it("dados reais: totais e linhas corretos, sem 'Cadastrado' nem 'Status' inventados", async () => {
    getFormattedUsers.mockResolvedValue(users);
    const { container } = render(<AcessoPage />);

    await waitFor(() =>
      expect(screen.getAllByText("ana").length).toBeGreaterThan(0),
    );
    expect(within(card("Total de Usuários")).getByText("3")).toBeTruthy();
    expect(within(card("Gestores")).getByText("1")).toBeTruthy();
    expect(within(card("Funcionários")).getByText("2")).toBeTruthy();

    expect(screen.queryByText(/cadastrado:?$/i)).toBeNull();
    expect(screen.queryByText("Status:")).toBeNull();
    expect(screen.queryByText("Ativo")).toBeNull();
    expect(screen.queryByText("Inativo")).toBeNull();
    // Nenhuma data inventada (antes: a data de hoje em cada linha).
    expect(container.textContent).not.toMatch(/\d{2}\/\d{2}\/\d{4}/);
    // O rótulo não afirma "ativos": o backend não informa situação.
    expect(screen.queryByText("Usuários ativos")).toBeNull();
  });

  it("carregando: totais desconhecidos aparecem como '—', não como 0", async () => {
    getFormattedUsers.mockReturnValue(new Promise(() => {}));
    render(<AcessoPage />);

    expect(within(card("Total de Usuários")).getByText("—")).toBeTruthy();
    expect(within(card("Gestores")).getByText("—")).toBeTruthy();
    expect(within(card("Funcionários")).getByText("—")).toBeTruthy();
    expect(screen.queryByText("Nenhum usuário cadastrado")).toBeNull();
  });

  it("lista realmente vazia: estado vazio e totais 0 (é dado real)", async () => {
    getFormattedUsers.mockResolvedValue([]);
    render(<AcessoPage />);

    await waitFor(() =>
      expect(
        screen.getAllByText("Nenhum usuário cadastrado").length,
      ).toBeGreaterThan(0),
    );
    expect(within(card("Total de Usuários")).getByText("0")).toBeTruthy();
  });

  it("REGRESSÃO: erro da API aparece como erro — não como 'Nenhum usuário cadastrado' nem totais 0", async () => {
    getFormattedUsers.mockRejectedValue(new Error("HTTP 500"));
    render(<AcessoPage />);

    await waitFor(() =>
      expect(screen.getAllByRole("alert").length).toBeGreaterThan(0),
    );
    expect(
      screen.getAllByText("Não foi possível carregar a lista de usuários.")
        .length,
    ).toBeGreaterThan(0);
    expect(screen.queryByText("Nenhum usuário cadastrado")).toBeNull();
    expect(within(card("Total de Usuários")).getByText("—")).toBeTruthy();
    expect(showError).toHaveBeenCalledWith(
      "Não foi possível carregar a lista de usuários",
    );
  });

  it("'Tentar novamente' refaz a consulta e, se der certo, mostra os dados", async () => {
    getFormattedUsers.mockRejectedValueOnce(new Error("HTTP 503"));
    getFormattedUsers.mockResolvedValue(users);
    render(<AcessoPage />);

    const retry = (
      await screen.findAllByRole("button", { name: "Tentar novamente" })
    )[0];
    fireEvent.click(retry);

    await waitFor(() =>
      expect(screen.getAllByText("bia").length).toBeGreaterThan(0),
    );
    expect(screen.queryAllByRole("alert").length).toBe(0);
    expect(within(card("Total de Usuários")).getByText("3")).toBeTruthy();
  });
});
