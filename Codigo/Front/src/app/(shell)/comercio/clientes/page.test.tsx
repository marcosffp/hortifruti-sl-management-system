/**
 * Lista de clientes (FRONT-014): falha de consulta não pode parecer "Nenhum cliente cadastrado".
 */
import { render, screen, waitFor } from "@testing-library/react";
import { beforeEach, describe, expect, it, vi } from "vitest";
import ClientesPage from "./page";

const getAllClients = vi.fn();
const fetchLastGroupingPerClient = vi.fn();
const showError = vi.fn();

vi.mock("@/services/purchase/clientService", () => ({
  clientService: { getAllClients: (...a: unknown[]) => getAllClients(...a) },
}));
vi.mock("@/services/purchase/combinedScoreService", () => ({
  combinedScoreService: {
    fetchLastGroupingPerClient: (...a: unknown[]) =>
      fetchLastGroupingPerClient(...a),
  },
}));
vi.mock("@/utils/common/toastUtils", () => ({
  showError: (...a: unknown[]) => showError(...a),
  showSuccess: vi.fn(),
}));
vi.mock("@/components/auth/RoleGuard", () => ({
  default: ({ children }: { children: React.ReactNode }) => <>{children}</>,
}));
vi.mock("next/navigation", () => ({
  useRouter: () => ({ push: vi.fn() }),
  usePathname: () => "/comercio/clientes",
}));

beforeEach(() => {
  getAllClients.mockReset();
  fetchLastGroupingPerClient.mockReset();
  showError.mockReset();
  vi.spyOn(console, "error").mockImplementation(() => {});
});

describe("clientes", () => {
  it("lista real: mostra o cliente e a data da última compra sem deslocar o dia", async () => {
    getAllClients.mockResolvedValue([
      {
        id: 1,
        clientName: "Mercado Boa Safra",
        nickname: "Boa Safra",
        email: "",
        phoneNumber: "",
        address: "",
        variablePrice: false,
      },
    ]);
    fetchLastGroupingPerClient.mockResolvedValue([
      { clientId: 1, confirmedAt: "2026-12-01", totalValue: 99.9 },
    ]);
    render(<ClientesPage />);

    await waitFor(() =>
      expect(screen.getAllByText(/Mercado Boa Safra/).length).toBeGreaterThan(
        0,
      ),
    );
    expect(screen.getAllByText(/01\/12\/2026/).length).toBeGreaterThan(0);
  });

  it("sem clientes: estado vazio legítimo", async () => {
    getAllClients.mockResolvedValue([]);
    fetchLastGroupingPerClient.mockResolvedValue([]);
    render(<ClientesPage />);

    await screen.findByText("Nenhum cliente cadastrado");
    expect(screen.queryByRole("alert")).toBeNull();
  });

  it("REGRESSÃO: erro da API mostra erro, não 'Nenhum cliente cadastrado'", async () => {
    getAllClients.mockRejectedValue(new Error("HTTP 500"));
    fetchLastGroupingPerClient.mockResolvedValue([]);
    render(<ClientesPage />);

    await screen.findByRole("alert");
    expect(
      screen.getByText("Não foi possível carregar a lista de clientes"),
    ).toBeTruthy();
    expect(screen.queryByText("Nenhum cliente cadastrado")).toBeNull();
    expect(showError).toHaveBeenCalled();
  });

  it("falha só no resumo de agrupamentos também é erro (não clientes com R$ 0 e '-')", async () => {
    getAllClients.mockResolvedValue([
      { id: 1, clientName: "Mercado Boa Safra", variablePrice: false },
    ]);
    fetchLastGroupingPerClient.mockRejectedValue(new Error("HTTP 503"));
    render(<ClientesPage />);

    await screen.findByRole("alert");
    expect(screen.queryByText(/Mercado Boa Safra/)).toBeNull();
  });
});
