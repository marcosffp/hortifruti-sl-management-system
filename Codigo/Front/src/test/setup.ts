import "@testing-library/jest-dom/vitest";
import { cleanup } from "@testing-library/react";
import { afterEach, vi } from "vitest";

afterEach(() => {
  cleanup();
  // Se um teste esqueceu de voltar aos timers reais, não deixa vazar para o próximo.
  vi.useRealTimers();
});
