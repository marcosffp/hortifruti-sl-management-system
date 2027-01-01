import { defineConfig } from "@playwright/test";

const FRONT_PORT = 3100;
const BACKEND_PORT = 4010;

/**
 * Testes de navegador do frontend. Rodam contra um backend SIMULADO (`e2e/mock-backend.mjs`):
 * nada aqui toca banco, e-mail, WhatsApp ou bancos reais.
 *
 * O Chrome é o já instalado na máquina (`channel: "chrome"`); no CI, `npx playwright install chrome`.
 */
/**
 * O backend simulado guarda estado em memória (`/__reset`, `/__calls`, `/__resolve`): os arquivos que o usam
 * rodam UM POR VEZ. Os arquivos abaixo só usam `page.route` (interceptação no navegador) e nunca chamam os
 * endpoints de controle do simulado, então podem rodar em paralelo entre si (validado: passam com 2 workers
 * e `fullyParallel`). Eles e os seriais NUNCA rodam ao mesmo tempo: `scripts/e2e.mjs` executa um projeto
 * depois do outro. Um arquivo novo cai, por padrão, no projeto SERIAL (o seguro).
 */
const PARALELOS = [
  "**/cartao-cnpj.spec.ts",
  "**/dados-populados.spec.ts",
  "**/interface.spec.ts",
  "**/seguranca.spec.ts",
];

export default defineConfig({
  testDir: "./e2e",
  // Sem `--workers`, um teste por vez (comportamento de sempre). `npm run test:e2e` usa `scripts/e2e.mjs`.
  workers: 1,
  fullyParallel: false,
  projects: [
    { name: "paralelos", testMatch: PARALELOS, fullyParallel: true },
    { name: "seriais", testMatch: "**/*.spec.ts", testIgnore: PARALELOS },
  ],
  retries: 0,
  timeout: 60_000,
  expect: { timeout: 10_000 },
  reporter: [["list"]],
  use: {
    baseURL: `http://127.0.0.1:${FRONT_PORT}`,
    channel: "chrome",
    trace: "retain-on-failure",
  },
  webServer: [
    {
      command: "node e2e/mock-backend.mjs",
      url: `http://127.0.0.1:${BACKEND_PORT}/__calls`,
      env: { MOCK_BACKEND_PORT: String(BACKEND_PORT) },
      // PW_REUSE=1: reaproveita servidores já de pé (iteração local; no CI sempre sobe do zero).
      reuseExistingServer: Boolean(process.env.PW_REUSE),
      timeout: 15_000,
    },
    {
      // Build de PRODUÇÃO (o `next dev` relaxa o CSP e não representa o que roda de verdade). Chama
      // `next build` direto, sem o `prebuild` (check-env), que exige BACKEND_URL https em produção:
      // aqui o backend é o simulado, em http local. O rewrite `/api` é fixado no build.
      // E2E_PREBUILT=1: o build já foi feito antes (no CI, em paralelo à instalação do Chrome), com as MESMAS
      // variáveis de `env` abaixo; só falta servir. Sem a variável, constrói aqui (uso local).
      command: `${process.env.E2E_PREBUILT ? "" : "npx next build && "}npx next start -p ${FRONT_PORT}`,
      url: `http://127.0.0.1:${FRONT_PORT}/login`,
      env: {
        BACKEND_URL: `http://127.0.0.1:${BACKEND_PORT}`,
        NEXT_PUBLIC_API_URL: "/api",
        NEXT_PUBLIC_WS_URL: `ws://127.0.0.1:${BACKEND_PORT}`,
        NEXT_TELEMETRY_DISABLED: "1",
      },
      reuseExistingServer: Boolean(process.env.PW_REUSE),
      timeout: 420_000,
    },
  ],
});
