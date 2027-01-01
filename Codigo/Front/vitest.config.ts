import { fileURLToPath } from "node:url";
import { defineConfig } from "vitest/config";

export default defineConfig({
  resolve: {
    alias: {
      "@": fileURLToPath(new URL("./src", import.meta.url)),
    },
  },
  test: {
    environment: "jsdom",
    include: ["src/**/*.test.{ts,tsx}"],
    globalSetup: ["./src/test/globalSetup.ts"],
    setupFiles: ["./src/test/setup.ts"],
    // Garante que mocks/spies criados com vi.fn/vi.spyOn/vi.stubGlobal não vazem entre testes.
    clearMocks: true,
    restoreMocks: true,
    unstubGlobals: true,
    unstubEnvs: true,
    // Valores fictícios: nenhum teste conversa com backend ou serviço real.
    env: {
      NEXT_PUBLIC_API_URL: "/api",
      NEXT_PUBLIC_WS_URL: "wss://backend.invalid",
    },
  },
});
