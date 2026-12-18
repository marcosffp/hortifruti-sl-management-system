import { fireEvent, render, screen } from "@testing-library/react";
import { describe, expect, it } from "vitest";
import ButtonLink from "./ButtonLink";

describe("ButtonLink", () => {
  it("é um único link (sem botão aninhado) com o destino e a aparência do Button", () => {
    render(
      <ButtonLink href="/acesso/novo" variant="outline">
        Cancelar
      </ButtonLink>,
    );
    const link = screen.getByRole("link", { name: "Cancelar" });
    expect(link).toHaveAttribute("href", "/acesso/novo");
    expect(link).toHaveClass("btn-outline");
    expect(link.querySelector("button")).toBeNull();
    expect(screen.queryByRole("button")).toBeNull();
  });

  it("disabled: aria-disabled, fora da ordem de Tab e não navega", () => {
    render(
      <ButtonLink href="/x" disabled>
        Cancelar
      </ButtonLink>,
    );
    const link = screen.getByRole("link", { name: "Cancelar" });
    expect(link).toHaveAttribute("aria-disabled", "true");
    expect(link).toHaveAttribute("tabindex", "-1");
    const notPrevented = fireEvent.click(link);
    expect(notPrevented).toBe(false);
  });
});
