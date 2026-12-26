/**
 * Testes de navegador (Etapa 5): CSP e headers EXATAMENTE como o Chrome os aplica, contra o build
 * de produção e o backend SIMULADO. Nenhuma requisição real a OpenStreetMap, Google ou OSRM: os
 * tiles são respondidos por `page.route`.
 */
import { expect, type Page, test } from "@playwright/test";

const PNG_1X1 = Buffer.from(
  "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNkYPhfDwAChwGA60e6kgAAAABJRU5ErkJggg==",
  "base64",
);

/** Registra violações de CSP ocorridas na página (evento `securitypolicyviolation`). */
async function watchViolations(page: Page) {
  await page.addInitScript(() => {
    const w = window as unknown as { __csp: string[] };
    w.__csp = [];
    document.addEventListener("securitypolicyviolation", (event) => {
      w.__csp.push(
        `${event.violatedDirective} ${event.blockedURI} ${event.sample}`.trim(),
      );
    });
  });
}

const violations = (page: Page) =>
  page.evaluate(() => (window as unknown as { __csp: string[] }).__csp);

test.describe("headers e CSP no navegador", () => {
  test("/login: headers de segurança presentes e sem X-Powered-By", async ({
    page,
  }) => {
    const response = await page.goto("/login");
    const headers = response?.headers() ?? {};

    expect(headers["x-powered-by"]).toBeUndefined();
    expect(headers["x-content-type-options"]).toBe("nosniff");
    expect(headers["x-frame-options"]).toBe("DENY");
    expect(headers["referrer-policy"]).toBe("strict-origin-when-cross-origin");
    expect(headers["permissions-policy"]).toContain("camera=(self)");
    expect(headers["strict-transport-security"]).toContain("max-age=");

    const csp = headers["content-security-policy"] ?? "";
    expect(csp).toMatch(/script-src 'self' 'nonce-[^']+' 'strict-dynamic'/);
    expect(csp).not.toContain("unsafe-eval");
    expect(csp).toContain("object-src 'none'");
    expect(csp).toContain("frame-ancestors 'none'");
    expect(csp).toContain("https://*.tile.openstreetmap.org");
    expect(csp).not.toContain("jsdelivr");
  });

  test("a aplicação carrega sem nenhuma violação de CSP (login e área logada)", async ({
    page,
  }) => {
    await watchViolations(page);
    const consoleErrors: string[] = [];
    page.on("console", (message) => {
      if (/Content Security Policy|Refused to/i.test(message.text())) {
        consoleErrors.push(message.text());
      }
    });

    await page.goto("/login");
    await expect(page.locator("body")).toBeVisible();
    expect(await violations(page)).toEqual([]);

    await page.goto("/notificacoes");
    await expect(page.getByText("Padaria Alfa")).toBeVisible();
    expect(await violations(page)).toEqual([]);
    expect(consoleErrors).toEqual([]);
  });

  test("tiles do OpenStreetMap carregam; outras origens de imagem são bloqueadas", async ({
    page,
  }) => {
    await watchViolations(page);
    await page.route("https://*.tile.openstreetmap.org/**", (route) =>
      route.fulfill({ status: 200, contentType: "image/png", body: PNG_1X1 }),
    );
    await page.goto("/login");

    const loaded = (src: string) =>
      page.evaluate(
        (url) =>
          new Promise<boolean>((resolve) => {
            const img = new Image();
            img.onload = () => resolve(true);
            img.onerror = () => resolve(false);
            img.src = url;
          }),
        src,
      );

    expect(await loaded("https://a.tile.openstreetmap.org/2/1/1.png")).toBe(
      true,
    );
    expect(await violations(page)).toEqual([]);

    expect(await loaded("https://imagem.evil.invalid/x.png")).toBe(false);
    expect(
      (await violations(page)).some((v) => v.includes("evil.invalid")),
    ).toBe(true);
  });

  test("handlers inline e CDN não autorizado são bloqueados", async ({
    page,
  }) => {
    // Nota: com 'strict-dynamic' (padrão do nonce no Next), <script> criado dinamicamente é
    // permitido por especificação; a defesa aqui é nonce + sem handlers inline (a ausência de unsafe-eval é verificada no header).
    await watchViolations(page);
    await page.goto("/login");

    await page.evaluate(() => {
      const holder = document.createElement("div");
      holder.innerHTML =
        '<img src="data:image/gif;base64,R0lGODlhAQABAAAAACw=" onload="window.__pwned = true">';
      document.body.appendChild(holder);

      const link = document.createElement("link");
      link.rel = "stylesheet";
      link.href =
        "https://cdn.jsdelivr.net/npm/bootstrap-icons@1.11.3/font/bootstrap-icons.css";
      document.head.appendChild(link);
    });
    await page.waitForTimeout(300);

    expect(
      await page.evaluate(
        () => (window as unknown as { __pwned?: boolean }).__pwned,
      ),
    ).toBeUndefined();
    const found = await violations(page);
    expect(found.some((v) => v.startsWith("script-src"))).toBe(true);
    expect(found.some((v) => v.includes("cdn.jsdelivr.net"))).toBe(true);
  });
});

test.describe("P-06 — sem unsafe-inline em estilos", () => {
  // Rotas renderizadas no servidor com conteúdo próprio (as demais montam no cliente, por CSSOM).
  for (const route of [
    "/login",
    "/landing",
    "/dispositivo/vincular",
    "/notificacoes",
    "/comercio/frete",
    "/lancamentos",
  ]) {
    test(`${route}: nenhuma violação de style-src-attr/style-src-elem`, async ({
      page,
    }) => {
      await watchViolations(page);
      await page.goto(route);
      await page.waitForTimeout(1200);
      const found = (await violations(page)).filter((v) =>
        v.startsWith("style-src"),
      );
      expect(found).toEqual([]);
    });
  }

  test("a política enviada não contém unsafe-inline", async ({ page }) => {
    const response = await page.goto("/login");
    const csp = response?.headers()["content-security-policy"] ?? "";
    expect(csp).not.toContain("'unsafe-inline'");
    expect(csp).toContain("style-src-attr 'unsafe-hashes' 'sha256-");
  });
});

test("P-06: fundos que viraram classe Tailwind mantêm a cor original (#d9f7e1)", async ({
  page,
}) => {
  for (const route of ["/login", "/dispositivo/vincular"]) {
    await page.goto(route);
    const background = await page.evaluate(
      () =>
        getComputedStyle(document.querySelector(".min-h-screen") as Element)
          .backgroundColor,
    );
    expect(background, route).toBe("rgb(217, 247, 225)");
  }
  // Logo com `w-auto h-auto` (antes inline): continua exibido, sem distorção forçada.
  await page.goto("/login");
  const logo = page.locator('img[alt="Logo Hortifruti"]').first();
  await expect(logo).toBeVisible();
  expect(
    await logo.evaluate((el) => getComputedStyle(el).width !== "0px"),
  ).toBe(true);
});

test("P-03: resposta de /api (rewrite) com os mesmos headers do backend: medição de duplicidade", async ({
  page,
}) => {
  const response = await page.request.get("/api/__whoami");
  const count = (name: string) =>
    response.headersArray().filter((h) => h.name.toLowerCase() === name).length;
  // O backend (Spring Security) e o Next definem ambos esses headers. Registrado como medição:
  // se aparecerem 2x, os valores são idênticos, o que os navegadores toleram.
  const nosniff = response
    .headersArray()
    .filter((h) => h.name.toLowerCase() === "x-content-type-options");
  console.log(
    `P-03 medição: x-content-type-options x${count("x-content-type-options")} ${JSON.stringify(nosniff.map((h) => h.value))}; x-frame-options x${count("x-frame-options")}`,
  );
  expect(count("x-content-type-options")).toBeGreaterThanOrEqual(1);
  // Nunca valores conflitantes.
  expect(new Set(nosniff.map((h) => h.value.toLowerCase())).size).toBe(1);
});
