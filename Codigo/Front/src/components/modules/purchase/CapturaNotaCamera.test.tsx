// @vitest-environment jsdom
import { act, render, screen } from "@testing-library/react";
import { beforeEach, describe, expect, it, vi } from "vitest";
import CapturaNotaCamera from "./CapturaNotaCamera";

const showError = vi.fn();
vi.mock("@/utils/common/toastUtils", () => ({
  showError: (m: string) => showError(m),
  showSuccess: vi.fn(),
}));

function pasteEvent(items: { kind: string; type: string; file?: File }[]) {
  const e = new Event("paste", { bubbles: true, cancelable: true });
  Object.defineProperty(e, "clipboardData", {
    value: {
      items: items.map((i) => ({
        kind: i.kind,
        type: i.type,
        getAsFile: () => i.file ?? null,
      })),
    },
  });
  return e;
}

describe("CapturaNotaCamera — colar imagem", () => {
  beforeEach(() => {
    showError.mockClear();
    URL.createObjectURL = vi.fn(() => "blob:preview");
    URL.revokeObjectURL = vi.fn();
  });

  it("carrega a imagem colada e habilita o envio", () => {
    render(<CapturaNotaCamera enviar={vi.fn()} mensagemSucesso="ok" />);
    expect(screen.getByRole("button", { name: "Enviar foto" })).toBeDisabled();
    const file = new File(["x"], "a.png", { type: "image/png" });
    act(() => {
      document.dispatchEvent(
        pasteEvent([{ kind: "file", type: "image/png", file }]),
      );
    });
    expect(screen.getByAltText("Preview da nota")).toBeTruthy();
    expect(
      screen.getByRole("button", { name: "Enviar foto" }),
    ).not.toBeDisabled();
  });

  it("avisa quando o conteúdo colado não é imagem", () => {
    render(<CapturaNotaCamera enviar={vi.fn()} mensagemSucesso="ok" />);
    document.dispatchEvent(
      pasteEvent([{ kind: "string", type: "text/plain" }]),
    );
    expect(showError).toHaveBeenCalledWith(
      "O conteúdo copiado não é uma imagem.",
    );
    expect(screen.getByRole("button", { name: "Enviar foto" })).toBeDisabled();
  });
});
