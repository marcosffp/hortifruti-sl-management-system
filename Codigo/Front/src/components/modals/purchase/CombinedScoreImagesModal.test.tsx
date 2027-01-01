import { fireEvent, render, screen, waitFor } from "@testing-library/react";
import { beforeEach, describe, expect, it, vi } from "vitest";
import CombinedScoreImagesModal from "./CombinedScoreImagesModal";

const fetchImages = vi.fn();
const downloadPhotosPdf = vi.fn();
const fetchPurchaseImage = vi.fn();

// Fronteira com a camada de dados: os hooks chamariam o backend.
vi.mock("@/hooks/purchase/useCombinedScore", () => ({
  useCombinedScore: () => ({ fetchImages, downloadPhotosPdf }),
}));
vi.mock("@/hooks/purchase/usePurchase", () => ({
  usePurchase: () => ({ fetchPurchaseImage }),
}));

const createObjectURL = vi.fn(() => "blob:foto-fake");
const revokeObjectURL = vi.fn();

async function abrirFotoAmpliada(onClose = vi.fn()) {
  const view = render(
    <CombinedScoreImagesModal
      combinedScoreId={7}
      scoreNumber="AG-7"
      clientName="Cliente Fake"
      onClose={onClose}
    />,
  );
  fireEvent.click(await screen.findByRole("button", { name: /ver foto/i }));
  const imagem = await screen.findByAltText("Comprovante da compra 11");
  return { ...view, imagem, overlay: imagem.closest("button") as HTMLElement };
}

beforeEach(() => {
  fetchImages.mockResolvedValue([
    { purchaseId: 11, purchaseDate: "2026-12-10T12:00:00", total: 50 },
  ]);
  fetchPurchaseImage.mockResolvedValue(new Blob(["x"], { type: "image/png" }));
  vi.stubGlobal(
    "URL",
    Object.assign(URL, { createObjectURL, revokeObjectURL }),
  );
});

describe("foto ampliada (overlay)", () => {
  it("o overlay é um <button type=button> que contém a imagem", async () => {
    const { imagem, overlay } = await abrirFotoAmpliada();

    expect(overlay.tagName).toBe("BUTTON");
    expect(overlay).toHaveAttribute("type", "button");
    expect(overlay).not.toHaveAttribute("role");
    expect(overlay).toContainElement(imagem);
    expect(imagem).toHaveAttribute("src", "blob:foto-fake");
  });

  it("mantém as classes que posicionam o overlay sobre a tela inteira", async () => {
    const { overlay } = await abrirFotoAmpliada();

    expect(overlay).toHaveClass("fixed", "inset-0", "flex", "z-[60]");
  });

  it("clicar no overlay fecha a foto e libera o object URL", async () => {
    const { overlay } = await abrirFotoAmpliada();

    fireEvent.click(overlay);

    await waitFor(() =>
      expect(screen.queryByAltText("Comprovante da compra 11")).toBeNull(),
    );
    expect(revokeObjectURL).toHaveBeenCalledWith("blob:foto-fake");
  });

  it("clicar na própria imagem também fecha (comportamento igual ao do <div> anterior)", async () => {
    const { imagem } = await abrirFotoAmpliada();

    fireEvent.click(imagem);

    await waitFor(() =>
      expect(screen.queryByAltText("Comprovante da compra 11")).toBeNull(),
    );
  });

  it("Escape com o foco no overlay fecha a foto", async () => {
    const { overlay } = await abrirFotoAmpliada();

    fireEvent.keyDown(overlay, { key: "Escape" });

    await waitFor(() =>
      expect(screen.queryByAltText("Comprovante da compra 11")).toBeNull(),
    );
  });

  it("outras teclas não fecham", async () => {
    const { overlay } = await abrirFotoAmpliada();

    fireEvent.keyDown(overlay, { key: "a" });

    expect(screen.getByAltText("Comprovante da compra 11")).toBeInTheDocument();
  });

  it("é focável por teclado e não é tab stop duplicado", async () => {
    const { overlay } = await abrirFotoAmpliada();

    overlay.focus();

    expect(overlay).toHaveFocus();
    expect(overlay).not.toHaveAttribute("tabindex");
  });

  it("não envia formulário ancestral (type=button)", async () => {
    const onSubmit = vi.fn((e: { preventDefault: () => void }) =>
      e.preventDefault(),
    );
    render(
      <form onSubmit={onSubmit}>
        <CombinedScoreImagesModal
          combinedScoreId={7}
          scoreNumber="AG-7"
          clientName={null}
          onClose={vi.fn()}
        />
      </form>,
    );
    fireEvent.click(await screen.findByRole("button", { name: /ver foto/i }));
    const imagem = await screen.findByAltText("Comprovante da compra 11");

    fireEvent.click(imagem.closest("button") as HTMLElement);

    expect(onSubmit).not.toHaveBeenCalled();
  });

  it("clicar no overlay não fecha o modal principal (onClose não é chamado)", async () => {
    const onClose = vi.fn();
    const { overlay } = await abrirFotoAmpliada(onClose);

    fireEvent.click(overlay);

    expect(onClose).not.toHaveBeenCalled();
  });
});
