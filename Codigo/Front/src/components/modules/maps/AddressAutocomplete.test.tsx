import { act, fireEvent, render, screen } from "@testing-library/react";
import { useState } from "react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import AddressAutocomplete from "./AddressAutocomplete";

type Pending = {
  query: string;
  signal?: AbortSignal;
  resolve: (items: { description: string; place_id: string }[]) => void;
};
let pending: Pending[];

vi.mock("@/services/maps/mapsService", () => ({
  getPlaceDetails: vi.fn(),
  getPlacesAutocomplete: (query: string, signal?: AbortSignal) =>
    new Promise((resolve, reject) => {
      pending.push({ query, signal, resolve: resolve as Pending["resolve"] });
      signal?.addEventListener("abort", () =>
        reject(new DOMException("Aborted", "AbortError")),
      );
    }),
}));

function Harness() {
  const [value, setValue] = useState("");
  return <AddressAutocomplete value={value} onChange={setValue} />;
}

beforeEach(() => {
  pending = [];
  vi.useFakeTimers();
  vi.spyOn(console, "error").mockImplementation(() => {});
});
afterEach(() => vi.useRealTimers());

const type = (text: string) =>
  fireEvent.change(screen.getByRole("textbox"), { target: { value: text } });

describe("AddressAutocomplete — consultas ao backend de mapas", () => {
  it("debounce: digitar rápido gera UMA consulta (a do texto final)", async () => {
    render(<Harness />);
    type("Rua");
    await act(() => vi.advanceTimersByTimeAsync(100));
    type("Rua A");
    await act(() => vi.advanceTimersByTimeAsync(100));
    type("Rua Ab");
    expect(pending).toHaveLength(0);
    await act(() => vi.advanceTimersByTimeAsync(300));
    expect(pending.map((p) => p.query)).toEqual(["Rua Ab"]);
  });

  it("nova consulta CANCELA a anterior, e a resposta antiga não sobrescreve a nova", async () => {
    render(<Harness />);
    type("Rua das");
    await act(() => vi.advanceTimersByTimeAsync(300));
    const first = pending[0];
    expect(first.signal?.aborted).toBe(false);

    type("Rua das Flores");
    await act(() => vi.advanceTimersByTimeAsync(300));
    expect(first.signal?.aborted).toBe(true);
    expect(pending).toHaveLength(2);

    await act(async () => {
      pending[1].resolve([
        { description: "Rua das Flores, 10", place_id: "p2" },
      ]);
    });
    expect(screen.getByText("Rua das Flores, 10")).toBeTruthy();
  });

  it("texto curto não consulta e cancela a consulta em andamento", async () => {
    render(<Harness />);
    type("Rua das");
    await act(() => vi.advanceTimersByTimeAsync(300));
    const first = pending[0];
    type("Ru");
    await act(() => vi.advanceTimersByTimeAsync(300));
    expect(first.signal?.aborted).toBe(true);
    expect(pending).toHaveLength(1);
  });

  it("desmontar cancela a consulta pendente", async () => {
    const { unmount } = render(<Harness />);
    type("Rua das");
    await act(() => vi.advanceTimersByTimeAsync(300));
    unmount();
    expect(pending[0].signal?.aborted).toBe(true);
  });
});
