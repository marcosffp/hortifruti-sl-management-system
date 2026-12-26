/**
 * FRONT-014 — falha ao carregar clientes aparece como erro, não como "Nenhum cliente encontrado".
 */
import { fireEvent, render, screen, waitFor } from "@testing-library/react";
import { beforeEach, describe, expect, it, vi } from "vitest";
import ClientSelector from "./ClientSelector";

const getAllClientsForSelection = vi.fn();

vi.mock("@/services/purchase/clientService", () => ({
  clientService: {
    getAllClientsForSelection: (...a: unknown[]) =>
      getAllClientsForSelection(...a),
  },
}));

beforeEach(() => {
  getAllClientsForSelection.mockReset();
  vi.spyOn(console, "error").mockImplementation(() => {});
});

const input = () => screen.getByLabelText("Cliente") as HTMLInputElement;

describe("ClientSelector", () => {
  it("lista real: sugere e seleciona o cliente", async () => {
    getAllClientsForSelection.mockResolvedValue([
      { clientId: 1, clientName: "Mercado Boa Safra", nickname: null },
    ]);
    const onSelect = vi.fn();
    render(<ClientSelector onClientSelect={onSelect} />);

    fireEvent.focus(input());
    fireEvent.change(input(), { target: { value: "boa" } });
    fireEvent.click(await screen.findByText("Mercado Boa Safra"));

    expect(onSelect).toHaveBeenCalledWith(
      expect.objectContaining({ clientId: 1 }),
    );
  });

  it("busca sem correspondência: 'Nenhum cliente encontrado' (estado vazio legítimo)", async () => {
    getAllClientsForSelection.mockResolvedValue([
      { clientId: 1, clientName: "Mercado Boa Safra", nickname: null },
    ]);
    render(<ClientSelector />);
    await waitFor(() => expect(getAllClientsForSelection).toHaveBeenCalled());

    fireEvent.focus(input());
    fireEvent.change(input(), { target: { value: "zzz" } });

    expect(await screen.findByText("Nenhum cliente encontrado")).toBeTruthy();
    expect(screen.queryByRole("alert")).toBeNull();
  });

  it("REGRESSÃO: erro da API mostra erro e NÃO 'Nenhum cliente encontrado'", async () => {
    getAllClientsForSelection.mockRejectedValue(new Error("HTTP 500"));
    render(<ClientSelector />);

    await screen.findByRole("alert");
    fireEvent.focus(input());
    fireEvent.change(input(), { target: { value: "boa" } });

    expect(
      screen.getByText(/Não foi possível carregar a lista de clientes/),
    ).toBeTruthy();
    expect(screen.queryByText("Nenhum cliente encontrado")).toBeNull();
  });
});
