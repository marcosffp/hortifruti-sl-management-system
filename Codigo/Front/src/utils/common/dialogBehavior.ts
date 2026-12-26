/**
 * Comportamento de acessibilidade compartilhado dos modais do sistema.
 *
 * Os ~30 modais são sobreposições `div.fixed.inset-0` escritas à mão. Em vez de repetir em cada um
 * o mesmo conjunto (papel de diálogo, nome, foco inicial, Esc, Tab preso, devolução do foco), este
 * módulo observa o documento e aplica o comportamento a qualquer sobreposição que apareça:
 *
 * - `role="dialog"` + `aria-modal` + `aria-labelledby` (primeiro título dentro do modal);
 * - foco vai para dentro do modal ao abrir e volta ao elemento que o abriu ao fechar;
 * - Tab/Shift+Tab circulam só dentro do modal;
 * - Esc fecha pelo mesmo caminho do mouse: clica em "Fechar"/"Cancelar" (se habilitado) ou, na falta
 *   dele, no fundo. Se o modal bloqueia o fechamento (operação em curso), nada acontece.
 *
 * Opt-outs: `data-dialog="ignore"` (sobreposições que não são diálogos, ex.: barra de progresso) e
 * `data-dialog-escape="own"` (o modal já trata o Esc sozinho).
 */

const OVERLAY_SELECTOR = "div.fixed.inset-0";
const FOCUSABLE =
  'a[href], button, input:not([type="hidden"]), select, textarea, summary, [tabindex]';
const CLOSE_LABEL = /^(fechar|cancelar|voltar)\b/i;

type Entry = { overlay: HTMLElement; opener: HTMLElement | null };

let titleCounter = 0;

function isOverlay(el: Element): el is HTMLElement {
  return (
    el instanceof HTMLElement &&
    el.matches(OVERLAY_SELECTOR) &&
    el.dataset.dialog !== "ignore" &&
    el.getAttribute("role") !== "alert" &&
    el.getAttribute("aria-hidden") !== "true" &&
    el.childElementCount > 0
  );
}

function focusableIn(root: HTMLElement): HTMLElement[] {
  return [...root.querySelectorAll<HTMLElement>(FOCUSABLE)].filter(
    (el) =>
      !el.hasAttribute("disabled") &&
      el.getAttribute("tabindex") !== "-1" &&
      !el.closest('[hidden], [aria-hidden="true"], [inert]'),
  );
}

function accessibleName(el: HTMLElement): string {
  return (el.getAttribute("aria-label") ?? el.textContent ?? "").trim();
}

function dismiss(overlay: HTMLElement) {
  const closer = [...overlay.querySelectorAll<HTMLElement>("button")].find(
    (b) => !b.hasAttribute("disabled") && CLOSE_LABEL.test(accessibleName(b)),
  );
  // Sem botão de fechar, o clique no próprio fundo (mesma regra do clique fora do modal).
  (closer ?? overlay).click();
}

export function installDialogBehavior(doc: Document = document): () => void {
  const known = new WeakSet<HTMLElement>();
  let stack: Entry[] = [];

  const register = (overlay: HTMLElement) => {
    if (known.has(overlay)) return;
    known.add(overlay);
    if (!overlay.hasAttribute("role")) overlay.setAttribute("role", "dialog");
    if (!overlay.hasAttribute("aria-modal")) {
      overlay.setAttribute("aria-modal", "true");
    }
    if (
      !overlay.hasAttribute("aria-label") &&
      !overlay.hasAttribute("aria-labelledby")
    ) {
      const heading = overlay.querySelector<HTMLElement>("h1, h2, h3");
      if (heading) {
        if (!heading.id) heading.id = `dialog-title-${++titleCounter}`;
        overlay.setAttribute("aria-labelledby", heading.id);
      }
    }
    const active = doc.activeElement;
    const opener =
      active instanceof HTMLElement && active !== doc.body ? active : null;
    stack.push({ overlay, opener });

    if (!overlay.contains(doc.activeElement)) {
      const [first] = focusableIn(overlay);
      if (first) {
        first.focus();
      } else {
        overlay.tabIndex = -1;
        overlay.focus();
      }
    }
  };

  const scan = (node: Node) => {
    if (!(node instanceof Element)) return;
    if (isOverlay(node)) register(node);
    for (const el of node.querySelectorAll(OVERLAY_SELECTOR)) {
      if (isOverlay(el)) register(el);
    }
  };

  const sweep = () => {
    const closed = stack.filter((e) => !e.overlay.isConnected);
    if (closed.length === 0) return;
    stack = stack.filter((e) => e.overlay.isConnected);
    // Devolve o foco a quem abriu o último modal fechado, se o foco se perdeu.
    const last = closed[0];
    const lost = !doc.activeElement || doc.activeElement === doc.body;
    if (lost && last.opener?.isConnected) last.opener.focus();
  };

  const observer = new MutationObserver((mutations) => {
    for (const m of mutations) for (const n of m.addedNodes) scan(n);
    sweep();
  });
  observer.observe(doc.body, { childList: true, subtree: true });
  scan(doc.body);

  const onKeyDown = (event: KeyboardEvent) => {
    const top = stack[stack.length - 1]?.overlay;
    if (!top) return;

    if (event.key === "Escape") {
      if (event.defaultPrevented || top.dataset.dialogEscape === "own") return;
      event.preventDefault();
      dismiss(top);
      return;
    }

    if (event.key === "Tab") {
      const items = focusableIn(top);
      if (items.length === 0) {
        event.preventDefault();
        top.focus();
        return;
      }
      const first = items[0];
      const last = items[items.length - 1];
      const active = doc.activeElement;
      if (!top.contains(active)) {
        event.preventDefault();
        first.focus();
      } else if (event.shiftKey && active === first) {
        event.preventDefault();
        last.focus();
      } else if (!event.shiftKey && active === last) {
        event.preventDefault();
        first.focus();
      }
    }
  };
  doc.addEventListener("keydown", onKeyDown);

  return () => {
    observer.disconnect();
    doc.removeEventListener("keydown", onKeyDown);
    stack = [];
  };
}
