import { fireEvent, render, screen } from "@testing-library/react";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { ApiError } from "@/utils/common/httpError";
import RouteError from "./RouteError";

vi.mock("next/link", () => ({
  default: ({
    href,
    children,
    ...rest
  }: {
    href: string;
    children: React.ReactNode;
  }) => (
    <a href={href} {...rest}>
      {children}
    </a>
  ),
}));

let logged: string[];
beforeEach(() => {
  logged = [];
  vi.spyOn(console, "error").mockImplementation((...a) => {
    logged.push(a.join(" "));
  });
});

describe("RouteError (error.tsx)", () => {
  it("erro inesperado: mensagem fixa, sem detalhes, com 'Tentar novamente' que chama reset", () => {
    const reset = vi.fn();
    const error = Object.assign(new TypeError("SEGREDO: dados internos"), {
      digest: "abc123",
      stack: "TypeError\n    at segredo (/app/x.js:1:1)",
    });
    render(<RouteError error={error} reset={reset} />);

    expect(screen.getByRole("alert").textContent).not.toMatch(
      /SEGREDO|at segredo|\/app/,
    );
    expect(screen.getByText("Algo deu errado")).toBeTruthy();
    expect(screen.getByText(/Código: abc123/)).toBeTruthy();
    fireEvent.click(screen.getByRole("button", { name: "Tentar novamente" }));
    expect(reset).toHaveBeenCalledTimes(1);
    expect(
      screen
        .getByRole("link", { name: "Ir para o início" })
        .getAttribute("href"),
    ).toBe("/");
    expect(logged.join(" ")).not.toMatch(/ {4}at /);
  });

  it("sessão expirada: oferece 'Entrar novamente' (link), não redireciona sozinho", () => {
    render(
      <RouteError error={new ApiError("x", 401) as never} reset={vi.fn()} />,
    );
    expect(
      screen
        .getByRole("link", { name: "Entrar novamente" })
        .getAttribute("href"),
    ).toBe("/login");
    expect(
      screen.queryByRole("button", { name: "Tentar novamente" }),
    ).toBeNull();
  });

  it("sem permissão: não oferece repetir (repetir não adianta)", () => {
    render(
      <RouteError error={new ApiError("x", 403) as never} reset={vi.fn()} />,
    );
    expect(screen.getByText("Sem permissão")).toBeTruthy();
    expect(
      screen.queryByRole("button", { name: "Tentar novamente" }),
    ).toBeNull();
  });

  it("backend indisponível: mensagem própria e nova tentativa", () => {
    render(
      <RouteError error={new ApiError("x", 503) as never} reset={vi.fn()} />,
    );
    expect(screen.getByText("Serviço indisponível")).toBeTruthy();
    expect(
      screen.getByRole("button", { name: "Tentar novamente" }),
    ).toBeTruthy();
  });

  it("nenhum elemento usa style inline (compatível com a CSP sem unsafe-inline)", () => {
    const { container } = render(
      <RouteError error={new Error("x")} reset={vi.fn()} fullPage />,
    );
    expect(container.querySelectorAll("[style]")).toHaveLength(0);
  });
});
