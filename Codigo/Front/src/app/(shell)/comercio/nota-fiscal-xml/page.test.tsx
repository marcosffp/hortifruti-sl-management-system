/**
 * Busca de XMLs (FRONT-014): falha da busca não pode virar "Nenhum XML encontrado".
 */
import { fireEvent, render, screen, waitFor } from "@testing-library/react";
import { beforeEach, describe, expect, it, vi } from "vitest";
import FiscalNoteXmlPage from "./page";

const getByPeriod = vi.fn();

vi.mock("@/services/invoice/fiscalNoteXmlStorageService", () => ({
  fiscalNoteXmlStorageService: {
    getByPeriod: (...a: unknown[]) => getByPeriod(...a),
    downloadXml: vi.fn(),
  },
}));
vi.mock("@/services/invoice/invoiceService", () => ({
  invoiceService: { downloadDanfe: vi.fn() },
}));
vi.mock("@/components/auth/RoleGuard", () => ({
  default: ({ children }: { children: React.ReactNode }) => <>{children}</>,
}));
vi.mock("@/utils/common/toastUtils", () => ({
  showError: vi.fn(),
  showSuccess: vi.fn(),
}));

beforeEach(() => {
  getByPeriod.mockReset();
  vi.spyOn(console, "error").mockImplementation(() => {});
});

const buscar = () =>
  fireEvent.click(screen.getByRole("button", { name: /buscar/i }));

describe("nota fiscal xml", () => {
  it("antes de buscar: orienta o usuário, sem afirmar que não há XML", () => {
    render(<FiscalNoteXmlPage />);
    expect(
      screen.getByText(/Selecione o período e clique em Buscar/),
    ).toBeTruthy();
    expect(screen.queryByText(/Nenhum XML encontrado/)).toBeNull();
  });

  it("busca sem resultados: estado vazio legítimo", async () => {
    getByPeriod.mockResolvedValue([]);
    render(<FiscalNoteXmlPage />);
    buscar();

    await screen.findByText(/Nenhum XML encontrado para o período selecionado/);
    expect(screen.queryByRole("alert")).toBeNull();
  });

  it("REGRESSÃO: erro da busca mostra erro, não 'Nenhum XML encontrado'", async () => {
    getByPeriod.mockRejectedValue(new Error("HTTP 500"));
    render(<FiscalNoteXmlPage />);
    buscar();

    await screen.findByRole("alert");
    expect(screen.getByText(/Não foi possível buscar os XMLs/)).toBeTruthy();
    expect(screen.queryByText(/Nenhum XML encontrado/)).toBeNull();
  });

  it("nova busca com sucesso limpa o erro anterior", async () => {
    getByPeriod.mockRejectedValueOnce(new Error("HTTP 500"));
    getByPeriod.mockResolvedValue([]);
    render(<FiscalNoteXmlPage />);
    buscar();
    await screen.findByRole("alert");

    buscar();
    await waitFor(() => expect(screen.queryByRole("alert")).toBeNull());
    await screen.findByText(/Nenhum XML encontrado/);
  });
});
