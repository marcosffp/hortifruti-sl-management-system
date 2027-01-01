import "@testing-library/jest-dom/vitest";
import { cleanup } from "@testing-library/react";
import { afterEach, vi } from "vitest";

// pdfjs-dist 6 traz o `@napi-rs/canvas` (opcional) hoistado na raiz; o jsdom o detecta e passa a ter
// canvas real, então o Chart.js inicializa de fato e exige ResizeObserver, que o jsdom não tem.
if (typeof globalThis.ResizeObserver === "undefined") {
  globalThis.ResizeObserver = class {
    observe() {}
    unobserve() {}
    disconnect() {}
  };
}

afterEach(() => {
  cleanup();
  // Se um teste esqueceu de voltar aos timers reais, não deixa vazar para o próximo.
  vi.useRealTimers();
});
