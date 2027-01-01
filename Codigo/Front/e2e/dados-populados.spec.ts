/**
 * Etapa 6 (fechamento) — telas com DADOS CONTROLADOS, no Chrome de verdade (build de produção).
 *
 * Boletos, Compras, Notificações, Frete e Dashboard foram inspecionados antes só vazios. Aqui o
 * navegador recebe fixtures locais (via `page.route` sobre `/api/**`, nos formatos dos contratos
 * existentes): muitos registros, nomes longos, valores grandes, datas vencidas/futuras/ausentes,
 * paginação. Nada vem de produção e nenhum serviço externo é chamado (hosts externos são
 * bloqueados). Em cada uma das 6 larguras verifica-se: sem rolagem horizontal da página, nenhum
 * conteúdo vazando para fora de um contêiner com rolagem, abas por teclado e modais.
 *
 * Opcionais (variáveis de ambiente): `SHOTS_DIR` salva screenshots; `AXE_CORE_PATH` aponta para o
 * `axe.min.js` (ferramenta externa, não é dependência do projeto) e liga a checagem axe-core.
 */
import { readFileSync } from "node:fs";
import { expect, type Page, test } from "@playwright/test";

const FRONT = "http://127.0.0.1:3100";
const SHOTS_DIR = process.env.SHOTS_DIR;
const AXE_CORE_PATH = process.env.AXE_CORE_PATH;

const WIDTHS: Array<[number, number]> = [
  [360, 740],
  [390, 844],
  [768, 1024],
  [1024, 768],
  [1280, 800],
  [1440, 900],
];

const LONG_NAME =
  "Comércio Atacadista de Frutas, Legumes e Verduras Irmãos Albuquerque Figueiredo e Associados Ltda";
const LONG_NAME_B =
  "Supermercado Bom Preço Distribuidora Regional de Alimentos";

// ---------------------------------------------------------------- fixtures (contratos existentes)

const iso = (offsetDays: number) => {
  const d = new Date(Date.UTC(2026, 11, 18));
  d.setUTCDate(d.getUTCDate() + offsetDays);
  return d.toISOString().slice(0, 10);
};

const clientName = (i: number) =>
  i % 4 === 0 ? LONG_NAME : i % 4 === 1 ? LONG_NAME_B : `Cliente ${i + 1} Ltda`;

const OPEN_BILLETS = Array.from({ length: 24 }, (_, i) => ({
  combinedScoreId: 100 + i,
  clientId: 1 + (i % 6),
  clientName: clientName(i),
  totalValue: i === 3 ? 1234567.89 : 150.5 + i * 997.31,
  dueDate: i % 7 === 6 ? null : iso(i - 12),
  yourNumber: i % 5 === 4 ? null : `${20260000 + i}`,
  confirmadoNoSicoob: i % 3 !== 0,
}));

const OPEN_INVOICES = Array.from({ length: 18 }, (_, i) => ({
  combinedScoreId: 300 + i,
  clientId: 1 + (i % 6),
  clientName: clientName(i + 1),
  totalValue: 89.9 + i * 1311.07,
  confirmedAt: `${iso(-i)}T10:30:00`,
  dueDate: i % 6 === 5 ? null : iso(i - 6),
  invoiceRef: i % 4 === 3 ? null : `NFE-2026-${String(i + 1).padStart(6, "0")}`,
}));

const SELECTION_CLIENTS = Array.from({ length: 30 }, (_, i) => ({
  clientId: i + 1,
  clientName: clientName(i),
  nickname: i % 3 === 0 ? `Apelido ${i + 1}` : null,
}));

const NOTIF_CLIENTS = Array.from({ length: 40 }, (_, i) => ({
  id: i + 1,
  clientName: clientName(i),
  nickname: i % 3 === 0 ? `Apelido ${i + 1}` : null,
  variablePrice: i % 5 === 0,
  document: `${10000000000 + i}`,
  phoneNumber: `3199999${String(1000 + i)}`,
  address: "Avenida Governador Valadares, 1500, Bairro Industrial, Santa Luzia",
  email: `compras.${i + 1}@exemplo-muito-longo-de-dominio.com.br`,
  stateRegistration: null,
  stateIndicator: null,
  cideCode: null,
  onlyBillet: i % 7 === 0,
  requiresPurchaseProof: false,
  lastPurchaseDate: iso(-i),
}));

const page_ = <T>(content: T[], number: number, totalPages: number) => ({
  content,
  totalElements: totalPages * 10,
  totalPages,
  number,
  size: 10,
  first: number === 0,
  last: number === totalPages - 1,
});

const PURCHASES = (n: number) =>
  Array.from({ length: 10 }, (_, i) => ({
    id: n * 10 + i + 1,
    purchaseDate: `${iso(-(n * 10 + i))}T08:00:00`,
    total: 480.25 + i * 733.19,
    updatedAt: `${iso(-(n * 10 + i))}T09:15:00`,
    combinedScoreId: i % 3 === 0 ? 500 + i : null,
    combinedScoreStatus:
      i % 3 === 0 ? (i % 2 === 0 ? "CONFIRMADO" : "CANCELADO") : null,
  }));

const SCORES = (n: number) =>
  Array.from({ length: 8 }, (_, i) => ({
    id: n * 8 + i + 1,
    clientId: 1,
    totalValue: 2210.4 + i * 4519.77,
    dueDate: i % 3 === 2 ? null : iso(i - 3),
    confirmedAt: `${iso(-i)}T11:00:00`,
    status: ["PENDENTE", "CONFIRMADO", "PAGO", "CANCELADO"][i % 4],
    hasBillet: i % 2 === 0,
    hasInvoice: i % 3 !== 0,
    yourNumber: i % 4 === 3 ? null : `${7000 + i}`,
    invoiceRef: i % 3 !== 0 ? `NFE-${i}` : null,
    periodStart: iso(-30 - i),
    periodEnd: iso(-i),
  }));

const MONTHS = ["Jul", "Ago", "Set", "Out", "Nov", "Dez"];
const DASHBOARD_FULL = {
  Totais: { TotalReceita: 1850432.55, TotalCusto: 1203118.2, MargemLucro: 35 },
  ReceitasPorTipo: { VendasCartao: 912340.1, VendasPix: 938092.45 },
  FluxoDeCaixa: Object.fromEntries(
    MONTHS.map((m, i) => [
      `${m}/2026`,
      { Receitas: 200000 + i * 41234.5, Despesas: 150000 + i * 17321.9 },
    ]),
  ),
  PorcentagemPorCategoria: Object.fromEntries(
    Array.from({ length: 14 }, (_, i) => [
      `Categoria de despesa número ${i + 1} com nome extenso`,
      { Porcentagem: 100 / 14, Valor: 10000 + i * 1234.5 },
    ]),
  ),
  RankingCategoriasGastos: Array.from({ length: 14 }, (_, i) => ({
    Categoria: `Categoria de despesa número ${i + 1} com nome extenso`,
    Rank: i + 1,
    Valor: 90000 - i * 4321.1,
  })),
  "Fluxo de Vendas": Object.fromEntries(
    Array.from({ length: 52 }, (_, i) => [
      `Semana ${i + 1} (${iso(-7 * (52 - i))})`,
      30000 + ((i * 7919) % 25000),
    ]),
  ),
  "Produtos em Alta": Array.from({ length: 10 }, (_, i) => ({
    Nome: `Produto fiscal com descrição bastante longa número ${i + 1}`,
    QuantidadeTotal: 1000 - i * 70,
    ValorTotal: 54000 - i * 3100.55,
  })),
  Top10ProdutosPorQuantidade: Array.from({ length: 10 }, (_, i) => ({
    Nome: `Produto fiscal com descrição bastante longa número ${i + 1}`,
    QuantidadeTotal: 1000 - i * 70,
  })),
};

const DASHBOARD_EMPTY = {
  Totais: { TotalReceita: 0, TotalCusto: 0, MargemLucro: 0 },
  ReceitasPorTipo: { VendasCartao: 0, VendasPix: 0 },
  FluxoDeCaixa: {},
  PorcentagemPorCategoria: {},
  RankingCategoriasGastos: [],
  "Fluxo de Vendas": {},
  "Produtos em Alta": [],
  Top10ProdutosPorQuantidade: [],
};

const FREIGHT_CONFIG = {
  kmPerLiterConsumption: 9.5,
  fuelPrice: 6.29,
  maintenanceCostPerKm: 0.35,
  tireCostPerKm: 0.12,
  depreciationCostPerKm: 0.4,
  insuranceCostPerKm: 0.08,
  baseSalary: 2400,
  chargesPercentage: 38,
  monthlyHoursWorked: 220,
  administrativeCostsPercentage: 10,
  marginPercentage: 25,
  fixedFee: 8,
};

const FAVORITES = Array.from({ length: 12 }, (_, i) => ({
  id: i + 1,
  name: `Cliente favorito ${i + 1} — ${LONG_NAME_B}`,
  address: `Rua Fictícia de Nome Bastante Extenso ${i + 1}, Bairro Jardim das Acácias, Santa Luzia - MG, 33000-000`,
  lat: -19.76 - i / 100,
  lng: -43.85 - i / 100,
}));

const PENDING_CAPTURES = Array.from({ length: 3 }, (_, i) => ({
  id: i + 1,
  status: i === 1 ? "ERRO" : "PENDENTE",
  createdAt: `${iso(-i)}T07:00:00`,
}));

type Mode = "dados" | "vazio" | "erro";

/** Responde `/api/**` com as fixtures e bloqueia qualquer host externo (tiles de mapa, fontes…). */
async function useFixtures(page: Page, mode: Mode = "dados") {
  await page.route(
    (url) => !["127.0.0.1", "localhost"].includes(url.hostname),
    (route) => route.abort(),
  );
  await page.route("**/api/**", async (route) => {
    const req = route.request();
    const url = new URL(req.url());
    const path = url.pathname.replace(/^\/api/, "");
    const method = req.method();
    const json = (body: unknown, status = 200) =>
      route.fulfill({
        status,
        contentType: "application/json",
        body: JSON.stringify(body),
      });
    if (path.startsWith("/auth") || path.startsWith("/maps")) {
      return route.fallback();
    }
    if (method !== "GET" && path !== "/distance") return route.fallback();

    if (mode === "erro") {
      return json({ message: "Falha simulada do servidor" }, 500);
    }
    const full = mode === "dados";
    if (path === "/billet/open") return json(full ? OPEN_BILLETS : []);
    if (path === "/invoices/open") return json(full ? OPEN_INVOICES : []);
    if (path === "/clients/for-selection") {
      return json(full ? SELECTION_CLIENTS : []);
    }
    if (path === "/clients") return json(full ? NOTIF_CLIENTS : []);
    if (/^\/clients\/\d+\/summary$/.test(path)) {
      return json({
        clientName: LONG_NAME,
        clientAddress:
          "Avenida Governador Valadares, 1500, Bairro Industrial, Santa Luzia - MG",
        totalProducts: 1284,
        totalValue: 98765.43,
      });
    }
    if (/^\/purchases\/client\/\d+\/ordered$/.test(path)) {
      const n = Number(url.searchParams.get("page") ?? 0);
      return json(full ? page_(PURCHASES(n), n, 3) : page_([], 0, 0));
    }
    if (path === "/combined-scores") {
      const n = Number(url.searchParams.get("page") ?? 0);
      return json(full ? page_(SCORES(n), n, 2) : page_([], 0, 0));
    }
    if (path === "/compras/notas/pendentes") {
      return json(full ? PENDING_CAPTURES : []);
    }
    if (path === "/dashboard") {
      return json(full ? DASHBOARD_FULL : DASHBOARD_EMPTY);
    }
    if (path === "/finance/bank-balance") {
      return json({
        saldoDisponivel: 123456.78,
        detalhado: true,
        consultadoEm: "2026-12-18T10:00:00",
      });
    }
    if (path === "/distance/freight-config") return json(FREIGHT_CONFIG);
    if (path === "/distance" && method === "POST") {
      return json({ distance: "12,4 km", duration: "27 min", freight: 63.84 });
    }
    return route.fallback();
  });
}

async function login(page: Page) {
  const response = await page.request.post(`${FRONT}/api/auth`, {
    data: { username: "gestor", password: "x" },
  });
  expect(response.ok()).toBe(true);
}

/**
 * Mede overflow: da página e de conteúdo que escapa da tela SEM estar dentro de um contêiner com
 * rolagem horizontal (esse é o caso legítimo de tabela larga em celular).
 */
async function measure(page: Page) {
  return page.evaluate(() => {
    const vw = document.documentElement.clientWidth;
    const scrolls = (el: Element) => {
      const o = getComputedStyle(el).overflowX;
      return o === "auto" || o === "scroll" || o === "hidden" || o === "clip";
    };
    const leaks: string[] = [];
    for (const el of document.querySelectorAll("main *")) {
      const r = el.getBoundingClientRect();
      if (r.width === 0 || r.height === 0) continue;
      if (r.right <= vw + 1 && r.left >= -1) continue;
      let p: Element | null = el.parentElement;
      let contained = false;
      while (p && p.tagName !== "BODY") {
        if (scrolls(p) && p.getBoundingClientRect().right <= vw + 1) {
          contained = true;
          break;
        }
        p = p.parentElement;
      }
      if (!contained && getComputedStyle(el).position !== "fixed") {
        leaks.push(
          `${el.tagName.toLowerCase()}.${String(el.className).slice(0, 50)} → ${Math.round(r.right)}/${vw}`,
        );
      }
    }
    return {
      page: document.documentElement.scrollWidth - innerWidth,
      leaks: leaks.slice(0, 4),
    };
  });
}

/** Primeiro elemento VISÍVEL com o texto (as telas têm tabela no desktop e cartões no celular). */
const visibleText = (page: Page, text: string) =>
  page.getByText(text).filter({ visible: true }).first();

/** O shell rola dentro do <main> (altura da janela fixa): amplia a janela para fotografar tudo. */
async function shot(page: Page, name: string, width: number) {
  if (!SHOTS_DIR) return;
  const size = page.viewportSize();
  const full = await page.evaluate(() => {
    const main = document.querySelector("main") as HTMLElement | null;
    const header = document.querySelector("header");
    return (main?.scrollHeight ?? 0) + (header?.clientHeight ?? 0);
  });
  if (size) {
    await page.setViewportSize({
      width: size.width,
      height: Math.min(Math.max(full, size.height), 6000),
    });
    await page.waitForTimeout(400);
  }
  await page.screenshot({ path: `${SHOTS_DIR}/${name}__${width}.png` });
  if (size) await page.setViewportSize(size);
}

async function axe(page: Page, label: string) {
  if (!AXE_CORE_PATH) return;
  await page.addScriptTag({ content: readFileSync(AXE_CORE_PATH, "utf8") });
  const violations = await page.evaluate(async () => {
    // biome-ignore lint/suspicious/noExplicitAny: axe é injetado em runtime
    const result = await (window as any).axe.run(document, {
      runOnly: ["wcag2a", "wcag2aa", "wcag21a", "wcag21aa", "best-practice"],
    });
    // biome-ignore lint/suspicious/noExplicitAny: formato do axe
    return result.violations.map((v: any) => `${v.id}(${v.nodes.length})`);
  });
  expect(violations, `axe em ${label}`).toEqual([]);
}

test.beforeEach(async ({ page }) => {
  await login(page);
});

async function expectLayout(page: Page, label: string) {
  const m = await measure(page);
  expect(m.page, `${label}: página além da tela`).toBeLessThanOrEqual(1);
  expect(m.leaks, `${label}: conteúdo vazando`).toEqual([]);
}

test.describe("estados populados em 6 larguras", () => {
  for (const [width, height] of WIDTHS) {
    test(`Cobranças — ${width}px`, async ({ page }) => {
      await page.setViewportSize({ width, height });
      await useFixtures(page);
      await page.goto("/comercio/boletos");

      await expect(visibleText(page, LONG_NAME)).toBeVisible();
      await expectLayout(page, "boletos em aberto");
      await shot(page, "boletos-abertos", width);
      if (width === 390) await axe(page, "boletos em aberto");

      await page.getByRole("tab", { name: "NF sem Boleto" }).click();
      await expect(visibleText(page, "NFE-2026-000001")).toBeVisible();
      await expectLayout(page, "NF sem boleto");
      await shot(page, "boletos-nf-sem-boleto", width);

      await page.getByRole("tab", { name: "Consultar Boleto" }).click();
      await expectLayout(page, "consultar boleto");
    });

    test(`Compras — ${width}px`, async ({ page }) => {
      await page.setViewportSize({ width, height });
      await useFixtures(page);
      await page.goto("/comercio/compras");

      // Seleciona um cliente de nome longo no seletor.
      const selector = page.getByPlaceholder("Digite o nome do cliente");
      await selector.click();
      await selector.fill("Comércio");
      await visibleText(page, LONG_NAME).click();

      await expect(visibleText(page, "98.765,43")).toBeVisible();
      await expectLayout(page, "compras: arquivos");
      await shot(page, "compras-arquivos", width);
      if (width === 390) await axe(page, "compras: arquivos");

      await page.getByRole("tab", { name: /Agrupados/ }).click();
      await expect(
        page.getByRole("tabpanel", { name: /Agrupados/ }),
      ).toBeVisible();
      await expectLayout(page, "compras: agrupados");
      await shot(page, "compras-agrupados", width);
    });

    test(`Notificações — ${width}px`, async ({ page }) => {
      await page.setViewportSize({ width, height });
      await useFixtures(page);
      await page.goto("/notificacoes");
      await expect(visibleText(page, LONG_NAME)).toBeVisible();
      await expectLayout(page, "notificações");
      await shot(page, "notificacoes", width);
      if (width === 390) await axe(page, "notificações");
    });

    test(`Frete — ${width}px`, async ({ page }) => {
      await page.addInitScript((favorites) => {
        localStorage.setItem("favoriteLocations", JSON.stringify(favorites));
      }, FAVORITES);
      await page.setViewportSize({ width, height });
      await useFixtures(page);
      await page.goto("/comercio/frete");
      await expect(
        page.getByRole("heading", { name: "Cálculo de Frete", level: 1 }),
      ).toBeVisible();
      await expectLayout(page, "frete");
      await shot(page, "frete", width);
      if (width === 390) await axe(page, "frete");
    });

    test(`Dashboard com dados e gráficos — ${width}px`, async ({ page }) => {
      await page.setViewportSize({ width, height });
      await useFixtures(page);
      await page.goto("/dashboard");
      await expect(page.locator("canvas").first()).toBeVisible({
        timeout: 20_000,
      });
      // Os gráficos animam; espera assentar antes de medir/fotografar.
      await page.waitForTimeout(1200);
      await expectLayout(page, "dashboard");
      const canvases = await page.locator("canvas").evaluateAll((els) =>
        els.map((c) => {
          const r = c.getBoundingClientRect();
          return { w: r.width, h: r.height, right: r.right };
        }),
      );
      expect(canvases.length).toBeGreaterThan(0);
      for (const c of canvases) {
        expect(c.w).toBeGreaterThan(100);
        expect(c.h).toBeGreaterThan(100);
        expect(c.right).toBeLessThanOrEqual(width + 1);
      }
      await shot(page, "dashboard-dados", width);
      if (width === 390) await axe(page, "dashboard com dados");
    });
  }
});

test.describe("estados vazio e erro", () => {
  for (const mode of ["vazio", "erro"] as const) {
    for (const route of [
      "/comercio/boletos",
      "/comercio/compras",
      "/notificacoes",
      "/dashboard",
    ]) {
      test(`${route} (${mode}) cabe em 360px`, async ({ page }) => {
        await page.setViewportSize({ width: 360, height: 740 });
        await useFixtures(page, mode);
        await page.goto(route);
        await expect(page.locator("h1").first()).toBeVisible();
        await page.waitForTimeout(500);
        await expectLayout(page, `${route} ${mode}`);
        await shot(page, `estado-${mode}-${route.replaceAll("/", "_")}`, 360);
      });
    }
  }
});

test.describe("abas migradas para Tabs", () => {
  test("Compras: setas/Home/End, aria-selected e painel", async ({ page }) => {
    await page.setViewportSize({ width: 390, height: 844 });
    await useFixtures(page);
    await page.goto("/comercio/compras");
    const tabs = page.getByRole("tablist", { name: "Seções de compras" });
    const arquivos = tabs.getByRole("tab", { name: "Arquivos" });
    const agrupados = tabs.getByRole("tab", { name: "Agrupados" });
    await expect(arquivos).toHaveAttribute("aria-selected", "true");
    await arquivos.focus();
    await page.keyboard.press("ArrowRight");
    await expect(agrupados).toHaveAttribute("aria-selected", "true");
    await expect(agrupados).toBeFocused();
    await expect(agrupados).toHaveAttribute("aria-controls", /compras-panel/);
    await page.keyboard.press("Home");
    await expect(arquivos).toHaveAttribute("aria-selected", "true");
    // Só a aba ativa aponta para o painel montado (sem aria-controls pendurado).
    await expect(agrupados).not.toHaveAttribute("aria-controls", /.+/);
  });

  test("Compras em 1280px mostra o rótulo completo", async ({ page }) => {
    await page.setViewportSize({ width: 1280, height: 800 });
    await useFixtures(page);
    await page.goto("/comercio/compras");
    await expect(
      page.getByRole("tab", { name: "Arquivos de Compra" }),
    ).toBeVisible();
    await expect(
      page.getByRole("tab", { name: "Produtos Agrupados" }),
    ).toBeVisible();
  });

  for (const [width, height] of [
    [360, 740],
    [1280, 800],
  ] as Array<[number, number]>) {
    test(`Favoritos (modal): abas por teclado e conteúdo cabe — ${width}px`, async ({
      page,
    }) => {
      await page.addInitScript((favorites) => {
        localStorage.setItem("favoriteLocations", JSON.stringify(favorites));
      }, FAVORITES);
      await page.setViewportSize({ width, height });
      await useFixtures(page);
      await page.goto("/comercio/frete");
      await page.getByRole("button", { name: /Favoritos/ }).click();
      const tabs = page.getByRole("tablist", { name: "Seções de locais" });
      await expect(tabs).toBeVisible();
      await tabs.getByRole("tab", { name: "Sacolão" }).focus();
      await page.keyboard.press("ArrowRight");
      const fav = tabs.getByRole("tab", { name: "Locais Favoritos" });
      await expect(fav).toHaveAttribute("aria-selected", "true");
      await expect(visibleText(page, "Cliente favorito 12")).toBeVisible();
      await shot(page, "modal-favoritos", width);
      const box = await tabs.boundingBox();
      expect((box?.x ?? 0) + (box?.width ?? 0)).toBeLessThanOrEqual(width + 1);
      if (width === 360) await axe(page, "modal favoritos");
      await page.keyboard.press("Escape");
    });

    test(`Configurações de frete (modal): 3 abas por teclado — ${width}px`, async ({
      page,
    }) => {
      await page.setViewportSize({ width, height });
      await useFixtures(page);
      await page.goto("/comercio/frete");
      await page
        .getByRole("button", { name: /Editar|Configur/i })
        .first()
        .click();
      const tabs = page.getByRole("tablist", {
        name: "Configurações de frete",
      });
      await expect(tabs).toBeVisible();
      await tabs.getByRole("tab", { name: "Veículo" }).focus();
      await page.keyboard.press("End");
      await expect(
        tabs.getByRole("tab", { name: "Margens e Taxas" }),
      ).toHaveAttribute("aria-selected", "true");
      await page.keyboard.press("ArrowLeft");
      await expect(
        tabs.getByRole("tab", { name: "Entregador" }),
      ).toHaveAttribute("aria-selected", "true");
      await shot(page, "modal-frete-config", width);
      if (width === 360) await axe(page, "modal frete config");
    });
  }
});

test.describe("atalhos do celular", () => {
  test("Dashboard não aparece duas vezes no grid de acesso rápido", async ({
    page,
  }) => {
    await page.setViewportSize({ width: 390, height: 844 });
    await useFixtures(page);
    await page.goto("/dashboard");
    const grid = page.getByRole("region", { name: "Acesso rápido" });
    await expect(grid).toBeVisible();
    const hrefs = await grid
      .getByRole("link")
      .evaluateAll((as) => as.map((a) => a.getAttribute("href")));
    expect(new Set(hrefs).size).toBe(hrefs.length);
    expect(hrefs.filter((h) => h === "/dashboard").length).toBeLessThanOrEqual(
      1,
    );
  });
});
