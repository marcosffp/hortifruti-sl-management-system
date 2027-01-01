/**
 * FRONT-008 e P-01 na interface, no Chrome real (build de produção, backend SIMULADO):
 * páginas de erro sob a CSP, falhas previsíveis do backend no dashboard e autocomplete de endereço
 * contra os endpoints /maps/* (cota, indisponibilidade, cancelamento). Nenhuma chamada ao Google.
 */
import { expect, type Page, test } from "@playwright/test";

const BACKEND = "http://127.0.0.1:4010";
const SALDO = {
  saldoDisponivel: 1234.5,
  detalhado: true,
  consultadoEm: "2026-12-18T10:00:00",
};
const NEXT_DEFAULT_ERROR = "This page couldn’t load";

async function resetMock(page: Page, scenario: Record<string, unknown> = {}) {
  await page.request.post(`${BACKEND}/__reset`, { data: { scenario } });
}

async function watchViolations(page: Page) {
  await page.addInitScript(() => {
    const w = window as unknown as { __csp: string[] };
    w.__csp = [];
    document.addEventListener("securitypolicyviolation", (e) => {
      w.__csp.push(`${e.violatedDirective} ${e.blockedURI}`);
    });
  });
}
const violations = (page: Page) =>
  page.evaluate(() => (window as unknown as { __csp: string[] }).__csp);

const mockBalance = (page: Page, status: number, body: unknown) =>
  page.route("**/api/finance/bank-balance", (route) =>
    route.fulfill({
      status,
      contentType: "application/json",
      body: JSON.stringify(body),
    }),
  );

test.beforeEach(async ({ page }) => resetMock(page));

test.describe("dashboard com o backend em falha (nunca a página padrão do Next)", () => {
  for (const [nome, status, body] of [
    ["HTTP 500", 500, { message: "falhou" }],
    ["HTTP 503", 503, {}],
    ["HTTP 403", 403, { message: "Acesso Negado" }],
    ["2xx fora do contrato ([])", 200, []],
    ["2xx com saldo inválido", 200, { saldoDisponivel: "muito" }],
  ] as const) {
    test(`${nome}: o dashboard continua utilizável e o cartão mostra o erro`, async ({
      page,
    }) => {
      await watchViolations(page);
      await mockBalance(page, status, body);
      await page.goto("/dashboard");

      await expect(
        page.getByRole("heading", { name: "Dashboard" }),
      ).toBeVisible();
      await expect(
        page.getByText("Saldo Disponível — Banco do Brasil"),
      ).toBeVisible();
      await expect(page.getByText(NEXT_DEFAULT_ERROR)).toHaveCount(0);
      // O erro é exibido DENTRO do cartão (texto de aviso), sem derrubar a página.
      await expect(page.locator("div.text-red-700").first()).toBeVisible();
      expect(await violations(page)).toEqual([]);
    });
  }

  test("HTTP 401: um único refresh, sem laço e sem redirecionar para o login", async ({
    page,
  }) => {
    let refreshes = 0;
    page.on("request", (r) => {
      if (r.url().endsWith("/api/auth/refresh")) refreshes++;
    });
    await mockBalance(page, 401, { message: "Sessão expirada" });
    await page.goto("/dashboard");
    await expect(page.locator("div.text-red-700").first()).toBeVisible();
    await page.waitForTimeout(800);
    expect(refreshes).toBeLessThanOrEqual(1);
    expect(new URL(page.url()).pathname).toBe("/dashboard");
  });

  test("backend inalcançável (rede): erro no cartão, página de pé", async ({
    page,
  }) => {
    await page.route("**/api/finance/bank-balance", (route) =>
      route.abort("connectionrefused"),
    );
    await page.goto("/dashboard");
    await expect(
      page.getByRole("heading", { name: "Dashboard" }),
    ).toBeVisible();
    await expect(page.locator("div.text-red-700").first()).toBeVisible({
      timeout: 15_000,
    });
    await expect(page.getByText(NEXT_DEFAULT_ERROR)).toHaveCount(0);
  });

  test("recuperação: o botão de atualizar refaz a consulta e o saldo aparece", async ({
    page,
  }) => {
    let ok = false;
    await page.route("**/api/finance/bank-balance", (route) =>
      ok
        ? route.fulfill({
            status: 200,
            contentType: "application/json",
            body: JSON.stringify(SALDO),
          })
        : route.fulfill({
            status: 500,
            contentType: "application/json",
            body: "{}",
          }),
    );
    await page.goto("/dashboard");
    await expect(page.locator("div.text-red-700").first()).toBeVisible();
    ok = true;
    await page.getByRole("button", { name: "Atualizar saldo" }).click();
    await expect(page.getByText(/1\.234,50/)).toBeVisible();
  });
});

test.describe("error boundary (erro inesperado de renderização)", () => {
  test("exibe tela amigável dentro do shell, sem vazar detalhes, sob a CSP, e recupera ao tentar de novo", async ({
    page,
  }) => {
    await watchViolations(page);
    await mockBalance(page, 200, SALDO);
    // Força um erro de RENDERIZAÇÃO real num componente filho (toLocaleString do cartão de saldo).
    await page.addInitScript(() => {
      const original = Number.prototype.toLocaleString;
      (window as unknown as { __crash: boolean }).__crash = true;
      Number.prototype.toLocaleString = function (
        ...args: Parameters<typeof original>
      ) {
        if ((window as unknown as { __crash: boolean }).__crash) {
          throw new Error(
            "SEGREDO-NAO-EXIBIR select * from users /app/src/x.ts",
          );
        }
        return original.apply(this, args);
      };
    });
    await page.goto("/dashboard");

    const alerta = page.getByRole("alert");
    await expect(alerta).toBeVisible();
    await expect(
      alerta.getByRole("heading", { name: "Algo deu errado" }),
    ).toBeVisible();
    await expect(page.getByText(NEXT_DEFAULT_ERROR)).toHaveCount(0);
    // Nada interno na tela.
    expect(await page.locator("body").innerText()).not.toMatch(
      /SEGREDO|select \* from|\/app\/src/,
    );
    // O shell (cabeçalho/menu) continua; só o conteúdo foi substituído.
    await expect(page.getByLabel("Conteúdo principal")).toBeVisible();
    await expect(page.locator("header").first()).toBeVisible();
    // Estilizado por classes (a CSP bloqueia <style> inline): o botão tem fundo colorido.
    const botao = page.getByRole("button", { name: "Tentar novamente" });
    expect(
      await botao.evaluate((el) => getComputedStyle(el).backgroundColor),
    ).not.toBe("rgba(0, 0, 0, 0)"); // a classe do botão foi aplicada pelo CSS
    expect(await violations(page)).toEqual([]);

    // Recuperação: corrige a causa e tenta de novo.
    await page.evaluate(() => {
      (window as unknown as { __crash: boolean }).__crash = false;
    });
    await botao.click();
    await expect(page.getByText(/1\.234,50/)).toBeVisible();
    await expect(
      page.getByRole("heading", { name: "Algo deu errado" }),
    ).toHaveCount(0);
  });

  test("not-found: página 404 própria, estilizada e sem violação de CSP", async ({
    page,
  }) => {
    await watchViolations(page);
    const response = await page.goto("/uma-rota-que-nao-existe");
    expect(response?.status()).toBe(404);
    await expect(
      page.getByRole("heading", { name: "Página não encontrada" }),
    ).toBeVisible();
    await expect(
      page.getByRole("link", { name: "Ir para o início" }),
    ).toBeVisible();
    expect(await violations(page)).toEqual([]);
  });
});

test.describe("autocomplete de endereço (backend /maps)", () => {
  const campo = (page: Page) =>
    page.getByPlaceholder("Digite o endereço de origem...");

  test("digitar mostra sugestões vindas do backend; a chave do Google nunca aparece no navegador", async ({
    page,
  }) => {
    const urls: string[] = [];
    page.on("request", (r) => urls.push(r.url()));
    await page.goto("/comercio/frete");
    await campo(page).fill("Rua das Flores");
    await expect(
      page.getByText("Rua das Flores - Cidade Fictícia"),
    ).toBeVisible();

    const mapas = urls.filter((u) => u.includes("/maps/"));
    expect(mapas.length).toBeGreaterThan(0);
    for (const u of urls) {
      expect(u).not.toMatch(/maps\.googleapis\.com|[?&]key=/i);
    }
  });

  test("cota esgotada (429): sem sugestões, sem erro de tela, e volta a funcionar depois", async ({
    page,
  }) => {
    await resetMock(page, { maps: "429" });
    await page.goto("/comercio/frete");
    await campo(page).fill("Rua das Flores");
    await page.waitForTimeout(900);
    await expect(page.getByText("Cidade Fictícia")).toHaveCount(0);
    await expect(page.getByText(NEXT_DEFAULT_ERROR)).toHaveCount(0);
    await expect(campo(page)).toBeVisible();

    await resetMock(page, { maps: "ok" });
    await campo(page).fill("Rua das Palmeiras");
    await expect(
      page.getByText("Rua das Palmeiras - Cidade Fictícia"),
    ).toBeVisible();
  });

  test("fornecedor fora do ar (502): mesma degradação suave", async ({
    page,
  }) => {
    await resetMock(page, { maps: "502" });
    await page.goto("/comercio/frete");
    await campo(page).fill("Rua das Flores");
    await page.waitForTimeout(900);
    await expect(page.getByText("Cidade Fictícia")).toHaveCount(0);
    await expect(campo(page)).toBeVisible();
  });

  test("digitação rápida: debounce e consulta anterior cancelada (poucas chamadas ao backend)", async ({
    page,
  }) => {
    await page.goto("/comercio/frete");
    await campo(page).pressSequentially("Avenida Brasil 123", { delay: 60 });
    await expect(
      page.getByText("Avenida Brasil 123 - Cidade Fictícia"),
    ).toBeVisible();
    const calls = (await (
      await page.request.get(`${BACKEND}/__calls`)
    ).json()) as Array<{ kind: string; key: string }>;
    const consultas = calls.filter(
      (c) => c.kind === "maps:/maps/places/autocomplete",
    );
    // 18 teclas a 60 ms: sem debounce seriam ~16 consultas; com debounce de 300 ms, 1 (no máximo 2).
    expect(consultas.length).toBeLessThanOrEqual(2);
    expect(consultas.at(-1)?.key).toBe("Avenida Brasil 123");
  });
});
