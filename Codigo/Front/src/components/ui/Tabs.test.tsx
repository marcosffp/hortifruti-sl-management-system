import { fireEvent, render, screen } from "@testing-library/react";
import { useState } from "react";
import { describe, expect, it } from "vitest";
import Tabs, { tabId, tabPanelId } from "./Tabs";

const ITEMS = [
  { id: "a", label: "Arquivos de Compra", shortLabel: "Arquivos" },
  { id: "b", label: "Produtos Agrupados", shortLabel: "Agrupados" },
  { id: "c", label: "Terceira" },
] as const;

function Harness({
  disabled,
  variant,
}: Readonly<{ disabled?: boolean; variant?: "underline" | "pill" }>) {
  const [value, setValue] = useState<"a" | "b" | "c">("a");
  return (
    <>
      <Tabs
        label="Seções"
        idPrefix="t"
        items={[...ITEMS]}
        value={value}
        onChange={setValue}
        disabled={disabled}
        variant={variant}
      />
      <div
        role="tabpanel"
        id={tabPanelId("t", value)}
        aria-labelledby={tabId("t", value)}
      >
        painel {value}
      </div>
    </>
  );
}

describe("Tabs", () => {
  it("setas, Home e End trocam a aba e movem o foco", () => {
    render(<Harness />);
    const [a, b, c] = screen.getAllByRole("tab");
    a.focus();
    fireEvent.keyDown(a, { key: "ArrowRight" });
    expect(b).toHaveAttribute("aria-selected", "true");
    expect(b).toHaveFocus();
    fireEvent.keyDown(b, { key: "End" });
    expect(c).toHaveAttribute("aria-selected", "true");
    fireEvent.keyDown(c, { key: "ArrowRight" });
    expect(a).toHaveAttribute("aria-selected", "true");
    fireEvent.keyDown(a, { key: "ArrowLeft" });
    expect(c).toHaveAttribute("aria-selected", "true");
    fireEvent.keyDown(c, { key: "Home" });
    expect(a).toHaveAttribute("aria-selected", "true");
  });

  it("só a aba ativa tem tabIndex 0 e aria-controls apontando para o painel montado", () => {
    render(<Harness />);
    const [a, b] = screen.getAllByRole("tab");
    expect(a).toHaveAttribute("tabindex", "0");
    expect(b).toHaveAttribute("tabindex", "-1");
    expect(a).toHaveAttribute("aria-controls", tabPanelId("t", "a"));
    expect(b).not.toHaveAttribute("aria-controls");
    expect(document.getElementById(tabPanelId("t", "a"))).not.toBeNull();
  });

  it("shortLabel renderiza as duas versões do rótulo (a CSS esconde uma)", () => {
    render(<Harness />);
    expect(screen.getAllByText("Arquivos de Compra")).toHaveLength(1);
    expect(screen.getAllByText("Arquivos")).toHaveLength(1);
  });

  it("disabled desabilita todas as abas", () => {
    render(<Harness disabled variant="underline" />);
    for (const tab of screen.getAllByRole("tab")) expect(tab).toBeDisabled();
  });
});
