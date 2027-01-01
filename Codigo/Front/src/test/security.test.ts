import { readdirSync, readFileSync, statSync } from "node:fs";
import { join, relative } from "node:path";
import { describe, expect, it } from "vitest";

const SRC = join(process.cwd(), "src");
const ROOT = process.cwd();

function walk(dir: string, out: string[] = []): string[] {
  for (const name of readdirSync(dir)) {
    const full = join(dir, name);
    if (statSync(full).isDirectory()) walk(full, out);
    else if (/\.(ts|tsx)$/.test(name) && !/\.test\.tsx?$/.test(name))
      out.push(full);
  }
  return out;
}

const files = walk(SRC).map((file) => ({
  path: relative(ROOT, file),
  text: readFileSync(file, "utf8"),
}));

describe("exposição de segredos e dados no bundle do navegador", () => {
  it("nenhuma variável NEXT_PUBLIC_* tem nome de segredo", () => {
    const names = new Set<string>();
    for (const { text } of files) {
      for (const match of text.matchAll(/NEXT_PUBLIC_[A-Z0-9_]+/g)) {
        names.add(match[0]);
      }
    }
    const envExample = readFileSync(join(ROOT, ".env.example"), "utf8");
    for (const match of envExample.matchAll(/NEXT_PUBLIC_[A-Z0-9_]+/g)) {
      names.add(match[0]);
    }
    expect(names.size).toBeGreaterThan(0);
    for (const name of names) {
      expect(name, name).not.toMatch(/KEY|SECRET|TOKEN|PASSWORD|PRIVATE/);
    }
  });

  it("nenhuma Server Action: o servidor Next não expõe endpoints POST públicos próprios", () => {
    const offenders = files
      .filter(({ text }) => /^["']use server["']/m.test(text))
      .map(({ path }) => path);
    expect(offenders).toEqual([]);
  });

  it("variáveis de servidor (não públicas) só são lidas em proxy.ts", () => {
    const offenders = files
      .filter(
        ({ path }) => path !== "src/proxy.ts" && !path.startsWith("src/test/"),
      )
      .filter(({ text }) =>
        /process\.env\.(?!NEXT_PUBLIC_|NODE_ENV\b)[A-Z_]+/.test(text),
      )
      .map(({ path }) => path);
    expect(offenders).toEqual([]);
  });

  it("a chave do Google e o BACKEND_URL não aparecem em nenhum código do frontend (só em next.config.ts)", () => {
    const users = files
      .filter(({ text }) =>
        /GOOGLE_MAPS_KEY|GOOGLE_PLACES_KEY|BACKEND_URL/.test(text),
      )
      .map(({ path }) => path);
    expect(users).toEqual([]);
    const config = readFileSync(join(ROOT, "next.config.ts"), "utf8");
    expect(config).not.toMatch(/GOOGLE_/);
  });

  it("nenhum componente de cliente importa o módulo de sessão do servidor", () => {
    const offenders = files
      .filter(({ text }) => /^["']use client["']/m.test(text))
      .filter(({ text }) => /from "@\/server\//.test(text))
      .map(({ path }) => path);
    expect(offenders).toEqual([]);
  });

  it("tokens de sessão não são gravados em localStorage/sessionStorage", () => {
    const offenders = files
      .filter(({ text }) =>
        /(localStorage|sessionStorage)\.setItem\(\s*["'`][^"'`]*(token|jwt|auth|senha|password)/i.test(
          text,
        ),
      )
      .map(({ path }) => path);
    expect(offenders).toEqual([]);
  });

  it("nenhum token vai para a URL (query string)", () => {
    const offenders = files
      .filter(({ text }) => /[?&](token|access_token|auth_token)=/i.test(text))
      .map(({ path }) => path);
    expect(offenders).toEqual([]);
  });

  it("source maps de produção ficam desligados e o header X-Powered-By é removido", () => {
    const config = readFileSync(join(ROOT, "next.config.ts"), "utf8");
    expect(config).toMatch(/productionBrowserSourceMaps:\s*false/);
    expect(config).toMatch(/poweredByHeader:\s*false/);
  });

  it("P-07: nenhum console.* fora do logger central (que mascara dados sensíveis)", () => {
    const offenders = files
      .filter(({ path }) => path !== "src/utils/common/logger.ts")
      .filter(({ text }) => /\bconsole\.[a-z]+\(/.test(text))
      .map(({ path }) => path);
    expect(offenders).toEqual([]);
  });

  it("P-07: ninguém passa o objeto de erro direto ao console por outro caminho", () => {
    const offenders = files
      .filter(({ text }) =>
        /\bconsole\s*\[|\bconsole\s*=|\.error\.bind/.test(text),
      )
      .map(({ path }) => path);
    expect(offenders).toEqual([]);
  });
});
