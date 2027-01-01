/**
 * Etapa 6 — interface, responsividade e acessibilidade, no Chrome de verdade (build de produção,
 * backend SIMULADO). Valida o que o usuário vê e usa: sem rolagem horizontal indevida em nenhuma
 * largura, um único <main> e um único <h1> por tela, menu lateral no celular, modais (nome, foco,
 * Esc, Tab preso, cabem na tela), abas por teclado, link "Pular para o conteúdo" e redução de
 * movimento. Nenhuma chamada a serviço externo.
 */
import { expect, type Page, test } from "@playwright/test";

const FRONT = "http://127.0.0.1:3100";

const WIDTHS: Array<[number, number]> = [
  [360, 740],
  [390, 844],
  [768, 1024],
  [1024, 768],
  [1280, 800],
  [1440, 900],
];

// Telas do shell que renderizam sem dados reais (o backend simulado devolve vazio/erro previsível).
const ROUTES = [
  "/dashboard",
  "/lancamentos",
  "/recebimentos-cartao",
  "/comercio/clientes",
  "/comercio/clientes/novo",
  "/comercio/frete",
  "/comercio/recomendacoes",
  "/comercio/nota-fiscal-xml",
  "/comercio/conversao-caixa",
  "/comercio/tabela-preco-cliente",
  "/comercio/compras",
  "/comercio/capturar-nota",
  "/comercio/boletos",
  "/notificacoes",
  "/backup",
  "/acesso",
  "/acesso/novo",
  "/perfil",
  "/admin",
];

async function login(page: Page) {
  const response = await page.request.post(`${FRONT}/api/auth`, {
    data: { username: "gestor", password: "x" },
  });
  expect(response.ok()).toBe(true);
}

test.beforeEach(async ({ page }) => {
  await login(page);
});

test.describe("layout em todas as larguras", () => {
  for (const [width, height] of WIDTHS) {
    test(`sem rolagem horizontal, 1 main e 1 h1 — ${width}px`, async ({
      page,
    }) => {
      await page.setViewportSize({ width, height });
      const problems: string[] = [];

      for (const route of ROUTES) {
        await page.goto(route);
        await expect(page.locator("main")).toHaveCount(1);
        await expect(page.locator("h1").first()).toBeVisible();
        const m = await page.evaluate(() => {
          const main = document.querySelector("main") as HTMLElement;
          return {
            doc: document.documentElement.scrollWidth - innerWidth,
            main: main.scrollWidth - main.clientWidth,
            h1: document.querySelectorAll("h1").length,
            url: location.pathname,
          };
        });
        if (m.url !== route)
          problems.push(`${route}: redirecionou para ${m.url}`);
        if (m.doc > 1)
          problems.push(`${route}: página ${m.doc}px além da tela`);
        if (m.main > 1)
          problems.push(`${route}: conteúdo ${m.main}px além do <main>`);
        if (m.h1 !== 1) problems.push(`${route}: ${m.h1} elementos <h1>`);
      }
      expect(problems).toEqual([]);
    });
  }
});

test.describe("navegação", () => {
  test("celular: menu abre, Esc fecha e links fechados saem da ordem de tabulação", async ({
    page,
  }) => {
    await page.setViewportSize({ width: 390, height: 844 });
    await page.goto("/lancamentos");

    const nav = page.getByRole("navigation", { name: "Menu principal" });
    await expect(nav).toBeHidden();

    await page.getByRole("button", { name: "Abrir menu" }).click();
    await expect(nav).toBeVisible();
    await expect(nav.getByRole("link", { name: "Dashboard" })).toBeVisible();

    await page.keyboard.press("Escape");
    await expect(nav).toBeHidden();
  });

  test("item atual é marcado com aria-current, inclusive em subrotas", async ({
    page,
  }) => {
    await page.setViewportSize({ width: 1280, height: 800 });
    await page.goto("/comercio/clientes/novo");

    const nav = page.getByRole("navigation", { name: "Menu principal" });
    // O grupo "Módulo Comércio" já nasce aberto na página dele.
    await expect(
      nav.getByRole("link", { name: "Gestão de Clientes" }),
    ).toHaveAttribute("aria-current", "page");
    await expect(
      nav.getByRole("link", { name: "Cálculo de Frete" }),
    ).not.toHaveAttribute("aria-current", "page");
  });

  test("link 'Pular para o conteúdo' é o primeiro foco e leva ao <main>", async ({
    page,
  }) => {
    await page.setViewportSize({ width: 1280, height: 800 });
    await page.goto("/backup");
    // Espera o shell montar (o AuthGuard confirma a sessão antes de renderizá-lo).
    await expect(page.getByRole("heading", { level: 1 })).toBeVisible();
    await page.keyboard.press("Tab");
    const skip = page.getByRole("link", { name: "Pular para o conteúdo" });
    await expect(skip).toBeFocused();
    await expect(skip).toBeVisible();
    await page.keyboard.press("Enter");
    await expect(page.locator("main")).toBeFocused();
  });
});

test.describe("modais", () => {
  for (const [width, height] of [
    [360, 740],
    [1280, 800],
  ] as Array<[number, number]>) {
    test(`excluir cliente — papel, nome, foco preso, Esc e posição (${width}px)`, async ({
      page,
    }) => {
      await page.setViewportSize({ width, height });
      await page.goto("/comercio/clientes");
      const trigger = page
        .getByRole("button", { name: "Excluir cliente Padaria Alfa" })
        .first();
      await expect(trigger).toBeVisible();
      await trigger.focus();
      await trigger.click();

      const dialog = page.getByRole("dialog");
      await expect(dialog).toBeVisible();
      await expect(dialog).toHaveAccessibleName(/.+/);

      // O painel do modal cabe na tela (não "abre fora da área visível").
      const panel = dialog.locator("> div").first();
      const box = await panel.boundingBox();
      expect(box).not.toBeNull();
      expect(box?.x).toBeGreaterThanOrEqual(0);
      expect((box?.x ?? 0) + (box?.width ?? 0)).toBeLessThanOrEqual(width + 1);
      expect(box?.y).toBeGreaterThanOrEqual(0);
      expect((box?.y ?? 0) + (box?.height ?? 0)).toBeLessThanOrEqual(
        height + 1,
      );

      // Tab nunca sai do modal.
      for (let i = 0; i < 6; i++) {
        await page.keyboard.press("Tab");
        const inside = await page.evaluate(() =>
          Boolean(document.activeElement?.closest('[role="dialog"]')),
        );
        expect(inside).toBe(true);
      }

      await page.keyboard.press("Escape");
      await expect(dialog).toBeHidden();
      // O foco volta ao botão que abriu o modal.
      await expect(trigger).toBeFocused();
    });
  }

  test("fundo do modal é translúcido (a tela por trás continua visível)", async ({
    page,
  }) => {
    await page.goto("/comercio/clientes");
    await page
      .getByRole("button", { name: "Excluir cliente Padaria Alfa" })
      .first()
      .click();
    const alpha = await page
      .getByRole("dialog")
      .evaluate((el) => getComputedStyle(el).backgroundColor);
    // Preto a 50% (o Chrome serializa como oklab(0 0 0 / 0.5)): com `bg-opacity-50` (removido no Tailwind v4) isso virava preto sólido.
    expect(alpha).toMatch(/[,/] 0?\.5\)$/);
  });
});

test.describe("abas de Cobranças", () => {
  test("setas do teclado trocam de aba e mostram o painel correspondente", async ({
    page,
  }) => {
    await page.setViewportSize({ width: 390, height: 844 });
    await page.goto("/comercio/boletos");

    const tabs = page.getByRole("tablist", { name: "Seções de cobranças" });
    const abertos = tabs.getByRole("tab", { name: "Boletos em Aberto" });
    const consultar = tabs.getByRole("tab", { name: "Consultar Boleto" });
    await expect(abertos).toHaveAttribute("aria-selected", "true");

    await abertos.focus();
    await page.keyboard.press("ArrowRight");
    await expect(consultar).toHaveAttribute("aria-selected", "true");
    await expect(consultar).toBeFocused();
    await expect(
      page.getByRole("tabpanel", { name: "Consultar Boleto" }),
    ).toBeVisible();

    await page.keyboard.press("End");
    await expect(
      tabs.getByRole("tab", { name: "NF sem Boleto" }),
    ).toHaveAttribute("aria-selected", "true");
  });
});

test.describe("foco e movimento", () => {
  test("todo controle focado por teclado tem indicador de foco visível", async ({
    page,
  }) => {
    await page.setViewportSize({ width: 1280, height: 800 });
    await page.goto("/lancamentos");
    const missing: string[] = [];
    for (let i = 0; i < 14; i++) {
      await page.keyboard.press("Tab");
      const info = await page.evaluate(() => {
        const el = document.activeElement as HTMLElement | null;
        if (!el || el === document.body) return null;
        const cs = getComputedStyle(el);
        const hasOutline =
          cs.outlineStyle !== "none" && Number.parseFloat(cs.outlineWidth) > 0;
        const hasShadow = cs.boxShadow !== "none";
        return {
          name: (el.getAttribute("aria-label") || el.textContent || el.tagName)
            .trim()
            .slice(0, 30),
          ok: hasOutline || hasShadow,
        };
      });
      if (info && !info.ok) missing.push(info.name);
    }
    expect(missing).toEqual([]);
  });

  test("prefers-reduced-motion elimina transições e animações", async ({
    page,
  }) => {
    await page.emulateMedia({ reducedMotion: "reduce" });
    await page.setViewportSize({ width: 390, height: 844 });
    await page.goto("/lancamentos");
    const duration = await page
      .locator("aside")
      .evaluate((el) => getComputedStyle(el).transitionDuration);
    // 0.01ms => "1e-05s" no Chrome.
    expect(Number.parseFloat(duration)).toBeLessThan(0.001);
  });
});

test.describe("telas públicas", () => {
  test("login, acesso negado e vincular dispositivo têm <main> e <h1>", async ({
    browser,
  }) => {
    const context = await browser.newContext({ baseURL: FRONT });
    const page = await context.newPage();
    for (const route of ["/login", "/acesso-negado", "/dispositivo/vincular"]) {
      await page.goto(route);
      await expect(page.locator("main")).toHaveCount(1);
      await expect(page.locator("h1")).toHaveCount(1);
    }
    await context.close();
  });
});
