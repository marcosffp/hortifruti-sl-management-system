/**
 * Testes de navegador (Etapa 4.2 a 4.4): envio de notificações e importação de extratos com
 * idempotência, cancelamento e resultado incerto — no Chrome de verdade, contra o backend SIMULADO
 * de `e2e/mock-backend.mjs`.
 *
 * O que NÃO cobrem: o backend real (isso é dos testes do backend, com MySQL real) e timeouts
 * reais de 60/120 s — a resposta perdida é simulada derrubando a conexão, que é o que o navegador
 * vê num timeout ou queda de rede. Os prazos em si estão em `transport.test.ts`.
 */
import { expect, type Page, test } from "@playwright/test";

const BACKEND = "http://127.0.0.1:4010";

type Scenario = {
  delayMs?: number;
  notification?: Record<number, "ok" | "drop" | "refuse">;
  sicoob?: "ok" | "drop-finished" | "drop-unknown";
  bb?: "ok" | "drop-finished" | "drop-unknown";
};

async function reset(page: Page, scenario: Scenario = {}) {
  const response = await page.request.post(`${BACKEND}/__reset`, {
    data: { scenario },
  });
  expect(response.ok()).toBe(true);
}

async function backendCalls(
  page: Page,
): Promise<Array<{ kind: string; clientId?: number; key: string }>> {
  return (await page.request.get(`${BACKEND}/__calls`)).json();
}

const count = (calls: Array<{ kind: string }>, kind: string) =>
  calls.filter((c) => c.kind === kind).length;

async function openNotificacoes(page: Page) {
  await page.goto("/notificacoes");
  await expect(page.getByText("Padaria Alfa")).toBeVisible();
  // Anexo obrigatório para enviar.
  await page
    .locator('input[type="file"]')
    .first()
    .setInputFiles({
      name: "nota.pdf",
      mimeType: "application/pdf",
      buffer: Buffer.from("%PDF-1.4 e2e"),
    });
  // Seleciona os 3 clientes elegíveis.
  for (const nome of ["Padaria Alfa", "Mercado Beta", "Sacolão Gama"]) {
    await page.getByRole("checkbox", { name: new RegExp(nome) }).check();
  }
}

const enviar = (page: Page) => page.getByRole("button", { name: /^Enviar/ });

test.describe("notificações", () => {
  test("envio confirmado: cada cliente enviado uma única vez, com a mesma chave", async ({
    page,
  }) => {
    await reset(page);
    await openNotificacoes(page);

    await enviar(page).click();

    await expect(
      page.getByText(/3 notificação\(ões\) enviada\(s\) com sucesso/).first(),
    ).toBeVisible();
    const calls = await backendCalls(page);
    expect(count(calls, "notification")).toBe(3);
    const keys = new Set(
      calls.filter((c) => c.kind === "notification").map((c) => c.key),
    );
    expect(keys.size).toBe(1); // uma chave por clique, reutilizada para todos
  });

  test("cancelar: o que não começou não é enviado; o que já saiu não é desfeito", async ({
    page,
  }) => {
    await reset(page, { delayMs: 1500 });
    await openNotificacoes(page);

    await enviar(page).click();
    await expect(
      page.getByRole("region", { name: "Andamento do envio" }),
    ).toBeVisible();
    await page.getByRole("button", { name: "Cancelar envio" }).click();
    await expect(page.getByText(/Cancelando…/).first()).toBeVisible();

    // Termina o cliente em andamento; os demais não são enviados.
    await expect(
      page.getByRole("region", { name: "Andamento do envio" }),
    ).toBeHidden({ timeout: 15_000 });
    await expect(page.getByText(/Cancelamento confirmado/)).toBeVisible();

    const calls = await backendCalls(page);
    expect(count(calls, "cancel")).toBe(1);
    expect(count(calls, "notification")).toBe(1); // só o que já estava em andamento
  });

  test("resultado incerto: aviso, sem reenvio automático, e verificação confirma", async ({
    page,
  }) => {
    await reset(page, { notification: { 2: "drop" } });
    await openNotificacoes(page);

    await enviar(page).click();

    const painel = page.getByRole("region", {
      name: "Resultado sem confirmação",
    });
    await expect(painel).toBeVisible();
    await expect(painel).toContainText("Mercado Beta");
    await expect(painel).toContainText(
      /Verifique o estado antes de enviar novamente/,
    );

    // Cada cliente saiu UMA vez: o cliente incerto não foi reenviado.
    let calls = await backendCalls(page);
    expect(
      calls.filter((c) => c.kind === "notification" && c.clientId === 2),
    ).toHaveLength(1);
    expect(count(calls, "notification")).toBe(3);

    // Um novo clique em "Enviar" NÃO reenvia: verifica primeiro.
    await enviar(page).click();
    await expect(painel).toBeVisible();
    calls = await backendCalls(page);
    expect(count(calls, "notification")).toBe(3);

    // O servidor passa a saber o desfecho; "Verificar status" o traz para a tela.
    await page.request.post(`${BACKEND}/__resolve`);
    await painel.getByRole("button", { name: "Verificar status" }).click();
    await expect(painel).toBeHidden();
    calls = await backendCalls(page);
    expect(count(calls, "notification")).toBe(3); // verificar nunca reenvia
  });
});

test.describe("importação de extratos", () => {
  const gerar = (page: Page) =>
    page.getByRole("button", { name: "Gerar Extratos" });

  test("sucesso: Sicoob e BB importados uma vez cada", async ({ page }) => {
    await reset(page);
    await page.goto("/lancamentos");

    await gerar(page).click();

    await expect(
      page.getByText(/3 lançamento\(s\) novo\(s\) salvo\(s\)/).first(),
    ).toBeVisible();
    await expect(
      page.getByText(/2 lançamento\(s\) novo\(s\) salvo\(s\)/).first(),
    ).toBeVisible();
    const calls = await backendCalls(page);
    expect(count(calls, "import-sicoob")).toBe(1);
    expect(count(calls, "import-bb")).toBe(1);
  });

  test("resposta perdida, servidor concluiu: a tela confirma pelo status, sem importar de novo", async ({
    page,
  }) => {
    await reset(page, { sicoob: "drop-finished" });
    await page.goto("/lancamentos");

    await gerar(page).click();

    await expect(
      page.getByText(/3 lançamento\(s\) novo\(s\) salvo\(s\)/).first(),
    ).toBeVisible();
    const calls = await backendCalls(page);
    expect(count(calls, "import-sicoob")).toBe(1); // nunca reimportado
    expect(count(calls, "status")).toBeGreaterThanOrEqual(1);
  });

  test("resposta perdida sem desfecho: incerto, nova importação bloqueada até verificar", async ({
    page,
  }) => {
    await reset(page, { sicoob: "drop-unknown" });
    await page.goto("/lancamentos");

    await gerar(page).click();

    await expect(page.getByText(/Verificar status/).first()).toBeVisible();
    await expect(
      page.getByText(/sem confirmação|não foi possível confirmar/i).first(),
    ).toBeVisible();
    let calls = await backendCalls(page);
    expect(count(calls, "import-sicoob")).toBe(1);

    // Gerar de novo NÃO repete a importação: verifica o estado primeiro.
    await gerar(page).click();
    calls = await backendCalls(page);
    expect(count(calls, "import-sicoob")).toBe(1);

    await page.request.post(`${BACKEND}/__resolve`);
    await page
      .getByRole("button", { name: "Verificar status" })
      .first()
      .click();
    await expect(
      page.getByText(/Estado da importação confirmado/),
    ).toBeVisible();
    calls = await backendCalls(page);
    expect(count(calls, "import-sicoob")).toBe(1); // verificar nunca reimporta
  });

  test("cancelar: o banco que não começou não é importado", async ({
    page,
  }) => {
    await reset(page, { delayMs: 1500 });
    await page.goto("/lancamentos");

    await gerar(page).click();
    await page.getByRole("button", { name: "Cancelar importação" }).click();

    await expect(page.getByText(/Cancelamento confirmado/)).toBeVisible({
      timeout: 15_000,
    });
    const calls = await backendCalls(page);
    expect(count(calls, "cancel")).toBe(1);
    expect(count(calls, "import-sicoob")).toBe(1); // o já iniciado é aguardado
    expect(count(calls, "import-bb")).toBe(0); // o que não começou não roda
  });
});
