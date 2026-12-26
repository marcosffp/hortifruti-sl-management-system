/**
 * P-04 — atributos dos cookies de sessão e o efeito de `SameSite=None` × `Lax`, no Chrome real.
 *
 * O backend é SIMULADO e emite os mesmos atributos do `AuthController` (HttpOnly; Secure;
 * SameSite configurável). `localhost` e `127.0.0.1` são SITES DIFERENTES para o navegador, o que
 * permite reproduzir um POST cross-site (formulário de "outro site") sem rede externa.
 *
 * O que NÃO prova: o backend real de homologação/produção nem o comportamento de outros
 * navegadores (só Chrome foi executado).
 */
import { expect, type Page, test } from "@playwright/test";

const BACKEND = "http://127.0.0.1:4010";
const FRONT = "http://127.0.0.1:3100";
const OTHER_SITE = "http://localhost:4010";

async function login(page: Page, sameSite: "None" | "Lax") {
  await page.request.post(`${BACKEND}/__reset`, {
    data: { scenario: { cookieSameSite: sameSite } },
  });
  const response = await page.request.post(`${FRONT}/api/auth`, {
    data: { username: "gestor", password: "x" },
  });
  expect(response.ok()).toBe(true);
}

const sessionCookies = (page: Page) =>
  page
    .context()
    .cookies()
    .then((jar) => jar.filter((c) => c.domain === "127.0.0.1"))
    .then((all) => ({
      access: all.find((c) => c.name === "auth_token"),
      refresh: all.find((c) => c.name === "refresh_token"),
    }));

/** O que o backend recebeu quando o "outro site" disparou a requisição contra o front. */
async function crossSiteRequest(page: Page, method: "POST" | "GET") {
  await page.goto(
    `${OTHER_SITE}/__attacker?method=${method}&target=${encodeURIComponent(`${FRONT}/api/__whoami`)}`,
  );
  await page.waitForURL(/\/api\/__whoami/);
  return JSON.parse(await page.locator("body").innerText());
}

for (const sameSite of ["None", "Lax"] as const) {
  test.describe(`cookies com SameSite=${sameSite}`, () => {
    test("atributos: HttpOnly, Secure, host-only, caminhos e expiração", async ({
      page,
    }) => {
      await login(page, sameSite);
      const { access, refresh } = await sessionCookies(page);

      expect(access).toMatchObject({
        httpOnly: true,
        secure: true,
        sameSite,
        path: "/",
      });
      expect(refresh).toMatchObject({
        httpOnly: true,
        secure: true,
        sameSite,
        path: "/api/auth",
      });
      // Host-only: sem `Domain`, o cookie pertence ao domínio do front e a mais nenhum.
      expect(access?.domain).toBe("127.0.0.1");
      expect(access?.expires).toBeGreaterThan(Date.now() / 1000);
      // Nunca visível ao JavaScript da página.
      await page.goto(`${FRONT}/login`);
      expect(await page.evaluate(() => document.cookie)).toBe("");
    });

    test("tráfego REAL do app (same-origin por /api) leva o cookie nos dois casos", async ({
      page,
    }) => {
      await login(page, sameSite);
      await page.goto(`${FRONT}/login`);
      const seen = await page.evaluate(async () => {
        const r = await fetch("/api/__whoami", { credentials: "include" });
        return r.json();
      });
      expect(seen.cookieSent).toBe(true);
    });

    test("logout apaga os dois cookies", async ({ page }) => {
      await login(page, sameSite);
      expect((await sessionCookies(page)).access).toBeDefined();
      await page.request.post(`${FRONT}/api/auth/logout`);
      const { access, refresh } = await sessionCookies(page);
      expect(access).toBeUndefined();
      expect(refresh).toBeUndefined();
    });
  });
}

for (const sameSite of ["None", "Lax"] as const) {
  test.describe(`refresh e escrita com SameSite=${sameSite}`, () => {
    test("o cookie de refresh só vai para /api/auth/*; o de acesso vai para toda a API", async ({
      page,
    }) => {
      await login(page, sameSite);
      await page.goto(`${FRONT}/login`);
      const fetchJson = (path: string, method = "GET") =>
        page.evaluate(
          async ([p, m]) =>
            (await fetch(p, { method: m, credentials: "include" })).json(),
          [path, method],
        );

      const geral = await fetchJson("/api/__whoami");
      expect(geral.cookieSent).toBe(true);
      expect(geral.refreshCookieSent).toBe(false); // Path=/api/auth: fora dele, nunca é enviado

      const auth = await fetchJson("/api/auth/__whoami");
      expect(auth.cookieSent).toBe(true);
      expect(auth.refreshCookieSent).toBe(true);
    });

    test("escrita same-origin (POST/PUT/DELETE) leva o cookie e a Origin do próprio front", async ({
      page,
    }) => {
      await login(page, sameSite);
      await page.goto(`${FRONT}/login`);
      for (const method of ["POST", "PUT", "DELETE"]) {
        const seen = await page.evaluate(
          async (m) =>
            (
              await fetch("/api/__whoami", {
                method: m,
                credentials: "include",
              })
            ).json(),
          method,
        );
        expect(seen.method, method).toBe(method);
        expect(seen.cookieSent, method).toBe(true);
        expect(seen.origin, method).toBe(FRONT);
      }
    });
  });
}

test.describe("o que muda para um site de terceiros", () => {
  test("None: um POST cross-site LEVA o cookie (a defesa é só a checagem de Origin do backend)", async ({
    page,
  }) => {
    await login(page, "None");
    const seen = await crossSiteRequest(page, "POST");
    expect(seen.cookieSent).toBe(true);
    expect(seen.origin).toBe(OTHER_SITE); // Origin estranha: o backend real responde 403
  });

  test("Lax: o mesmo POST cross-site NÃO leva o cookie (o navegador já barra)", async ({
    page,
  }) => {
    await login(page, "Lax");
    const seen = await crossSiteRequest(page, "POST");
    expect(seen.cookieSent).toBe(false);
  });

  test("None: um POST cross-site até o endpoint de refresh LEVA o cookie de refresh; Lax não", async ({
    page,
  }) => {
    for (const [sameSite, esperado] of [
      ["None", true],
      ["Lax", false],
    ] as const) {
      await login(page, sameSite);
      await page.goto(
        `${OTHER_SITE}/__attacker?method=POST&target=${encodeURIComponent(`${FRONT}/api/auth/__whoami`)}`,
      );
      await page.waitForURL(/\/api\/auth\/__whoami/);
      const seen = JSON.parse(await page.locator("body").innerText());
      expect(seen.refreshCookieSent, sameSite).toBe(esperado);
      await page.context().clearCookies();
    }
  });

  test("Lax: navegação cross-site por GET (ex.: link recebido) continua levando o cookie", async ({
    page,
  }) => {
    await login(page, "Lax");
    const seen = await crossSiteRequest(page, "GET");
    expect(seen.cookieSent).toBe(true);
  });
});
