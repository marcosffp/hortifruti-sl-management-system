/**
 * FRONT-020: o cálculo de frete avisa por toast (nunca `alert()`), e uma falha não deixa o botão
 * preso em "Calculando..." (antes o `setTimeout(async ...)` não tratava a rejeição).
 */
import { act, fireEvent, render, screen } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { ApiError, ApiTransportError } from "@/utils/common/httpError";
import * as toastUtils from "@/utils/common/toastUtils";
import FreightCalculationPage from "./page";

const freight = vi.hoisted(() => ({ calculateFreight: vi.fn() }));
vi.mock("@/services/freight/freightService", () => ({
  freightService: freight,
}));
vi.mock("@/utils/common/toastUtils", () => ({
  showError: vi.fn(),
  showSuccess: vi.fn(),
  showInfo: vi.fn(),
}));
vi.mock("@/components/auth/RoleGuard", () => ({
  default: ({ children }: { children: React.ReactNode }) => <>{children}</>,
}));
vi.mock("@/components/modules/freight/FreightConfigInfo", () => ({
  default: () => null,
}));
vi.mock("@/components/modules/maps/Map", () => ({ default: () => null }));
vi.mock("@/components/modals/freight/FavoritesModal", () => ({
  default: () => null,
}));
vi.mock("@/components/modules/maps/AddressAutocomplete", () => ({
  default: ({
    id,
    onAddressSelect,
  }: {
    id: string;
    onAddressSelect: (a: { address: string; lat: number; lng: number }) => void;
  }) => (
    <button
      type="button"
      onClick={() => onAddressSelect({ address: `end-${id}`, lat: 1, lng: 2 })}
    >
      escolher {id}
    </button>
  ),
}));

beforeEach(() => {
  vi.useFakeTimers();
  vi.stubGlobal("alert", vi.fn());
  vi.spyOn(console, "error").mockImplementation(() => {});
});

afterEach(() => {
  vi.useRealTimers();
});

function pickBoth() {
  fireEvent.click(screen.getByText("escolher frete-origem"));
  fireEvent.click(screen.getByText("escolher frete-destino"));
}

async function calculate() {
  fireEvent.click(screen.getByRole("button", { name: /calcular frete/i }));
  await act(async () => {
    await vi.advanceTimersByTimeAsync(2_000);
  });
}

describe("cálculo de frete", () => {
  it("sucesso: mostra o valor e não notifica erro", async () => {
    freight.calculateFreight.mockResolvedValue({
      freight: 42.5,
      distance: "10 km",
      duration: "20 min",
    });
    render(<FreightCalculationPage />);
    pickBoth();

    await calculate();

    expect(screen.getByText("R$ 42,50")).toBeTruthy();
    expect(toastUtils.showError).not.toHaveBeenCalled();
    expect(globalThis.alert).not.toHaveBeenCalled();
  });

  it("falha: UM toast com a mensagem e o botão volta ao normal (não fica em 'Calculando...')", async () => {
    freight.calculateFreight.mockRejectedValue(
      new ApiError("Rota indisponível", 502, { fromBackend: true }),
    );
    render(<FreightCalculationPage />);
    pickBoth();

    await calculate();

    expect(toastUtils.showError).toHaveBeenCalledTimes(1);
    expect(toastUtils.showError).toHaveBeenCalledWith(
      "Erro ao calcular o frete: Rota indisponível",
    );
    expect(screen.queryByText(/calculando/i)).toBeNull();
    expect(
      (
        screen.getByRole("button", {
          name: /calcular frete/i,
        }) as HTMLButtonElement
      ).disabled,
    ).toBe(false);
    expect(globalThis.alert).not.toHaveBeenCalled();
  });

  it("timeout/rede: mensagem de comunicação e o botão é liberado para nova tentativa", async () => {
    freight.calculateFreight.mockRejectedValue(
      new ApiTransportError("timeout", "GET"),
    );
    render(<FreightCalculationPage />);
    pickBoth();

    await calculate();

    expect(vi.mocked(toastUtils.showError).mock.calls[0][0]).toMatch(
      /demorou demais/i,
    );
    expect(screen.queryByText(/calculando/i)).toBeNull();
  });

  it("cancelamento intencional não é exibido como erro", async () => {
    freight.calculateFreight.mockRejectedValue(
      new DOMException("cancelada", "AbortError"),
    );
    render(<FreightCalculationPage />);
    pickBoth();

    await calculate();

    expect(toastUtils.showError).not.toHaveBeenCalled();
  });

  it("desmontar durante a espera cancela o cálculo (nenhuma chamada nem atualização de estado)", async () => {
    freight.calculateFreight.mockResolvedValue({
      freight: 1,
      distance: "1 km",
      duration: "1 min",
    });
    const { unmount } = render(<FreightCalculationPage />);
    pickBoth();
    fireEvent.click(screen.getByRole("button", { name: /calcular frete/i }));

    unmount();
    await act(async () => {
      await vi.advanceTimersByTimeAsync(5_000);
    });

    expect(freight.calculateFreight).not.toHaveBeenCalled();
  });
});
