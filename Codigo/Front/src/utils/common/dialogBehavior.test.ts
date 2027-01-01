// @vitest-environment jsdom
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { installDialogBehavior } from "./dialogBehavior";

const tick = () => new Promise((resolve) => setTimeout(resolve, 0));

function openModal(html: string, attrs = ""): HTMLElement {
  const wrapper = document.createElement("div");
  wrapper.innerHTML = `<div class="fixed inset-0 z-50" ${attrs}>${html}</div>`;
  const overlay = wrapper.firstElementChild as HTMLElement;
  document.body.appendChild(overlay);
  return overlay;
}

function press(key: string, init: KeyboardEventInit = {}) {
  const event = new KeyboardEvent("keydown", {
    key,
    bubbles: true,
    cancelable: true,
    ...init,
  });
  document.dispatchEvent(event);
  return event;
}

describe("installDialogBehavior", () => {
  let dispose: () => void;
  let opener: HTMLButtonElement;

  beforeEach(() => {
    document.body.innerHTML = "";
    opener = document.createElement("button");
    opener.textContent = "Abrir";
    document.body.appendChild(opener);
    opener.focus();
    dispose = installDialogBehavior();
  });

  afterEach(() => dispose());

  it("marca a sobreposição como diálogo modal nomeado pelo primeiro título", async () => {
    const overlay = openModal(
      '<div><h2>Excluir cliente</h2><button type="button">Cancelar</button></div>',
    );
    await tick();

    expect(overlay.getAttribute("role")).toBe("dialog");
    expect(overlay.getAttribute("aria-modal")).toBe("true");
    const titleId = overlay.getAttribute("aria-labelledby");
    expect(titleId).toBeTruthy();
    expect(document.getElementById(titleId as string)?.textContent).toBe(
      "Excluir cliente",
    );
  });

  it("move o foco para dentro e o devolve a quem abriu quando o modal fecha", async () => {
    const overlay = openModal(
      '<h2>T</h2><button type="button">Salvar</button>',
    );
    await tick();
    expect(overlay.contains(document.activeElement)).toBe(true);

    overlay.remove();
    await tick();
    expect(document.activeElement).toBe(opener);
  });

  it("Esc aciona o botão Fechar/Cancelar habilitado (mesmo caminho do mouse)", async () => {
    const onCancel = vi.fn();
    const overlay = openModal(
      '<h2>T</h2><button type="button" id="x">Cancelar</button>',
    );
    overlay.querySelector("#x")?.addEventListener("click", onCancel);
    await tick();

    const event = press("Escape");
    expect(onCancel).toHaveBeenCalledTimes(1);
    expect(event.defaultPrevented).toBe(true);
  });

  it("Esc cai no clique do fundo quando o botão de fechar está desabilitado", async () => {
    const overlay = openModal(
      '<h2>T</h2><button type="button" disabled>Fechar</button>',
    );
    const backdropClick = vi.fn();
    overlay.addEventListener("click", (e) => {
      // Mesmo guarda dos modais reais: só fecha se o clique foi no fundo e não há operação.
      if (e.target === overlay) backdropClick();
    });
    await tick();

    press("Escape");
    // Sem botão utilizável, o clique cai no fundo — que decide se fecha (aqui, o handler é chamado).
    expect(backdropClick).toHaveBeenCalledTimes(1);
  });

  it("respeita data-dialog-escape=own e Esc já tratado", async () => {
    const onClose = vi.fn();
    const overlay = openModal(
      '<h2>T</h2><button type="button" id="x">Fechar</button>',
      'data-dialog-escape="own"',
    );
    overlay.querySelector("#x")?.addEventListener("click", onClose);
    await tick();
    press("Escape");
    expect(onClose).not.toHaveBeenCalled();

    const other = openModal(
      '<h2>T</h2><button type="button" id="y">Fechar</button>',
    );
    other.querySelector("#y")?.addEventListener("click", onClose);
    await tick();
    const handled = (e: KeyboardEvent) => e.preventDefault();
    document.addEventListener("keydown", handled, { capture: true });
    press("Escape");
    document.removeEventListener("keydown", handled, { capture: true });
    expect(onClose).not.toHaveBeenCalled();
  });

  it("Tab e Shift+Tab circulam apenas dentro do modal", async () => {
    const overlay = openModal(
      '<h2>T</h2><input id="a"><button type="button" id="b">OK</button>',
    );
    await tick();
    const a = overlay.querySelector("#a") as HTMLElement;
    const b = overlay.querySelector("#b") as HTMLElement;

    b.focus();
    const forward = press("Tab");
    expect(forward.defaultPrevented).toBe(true);
    expect(document.activeElement).toBe(a);

    const back = press("Tab", { shiftKey: true });
    expect(back.defaultPrevented).toBe(true);
    expect(document.activeElement).toBe(b);
  });

  it("ignora indicadores de progresso (role=alert) e sobreposições opt-out", async () => {
    const alert = openModal("<p>Carregando</p>", 'role="alert"');
    const ignored = openModal("<p>x</p>", 'data-dialog="ignore"');
    await tick();

    expect(alert.getAttribute("aria-modal")).toBeNull();
    expect(ignored.getAttribute("role")).toBeNull();
  });
});
