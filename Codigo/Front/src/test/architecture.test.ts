/**
 * Regras estruturais da Etapa 4, verificadas no código-fonte para não regredirem:
 * transporte HTTP central (FRONT-009), `window.fetch` nativo (FRONT-018), feedback sem diálogos
 * nativos (FRONT-020) e downloads/Object URLs consolidados (FRONT-027).
 */
import { readdirSync, readFileSync } from "node:fs";
import { join, relative } from "node:path";
import { describe, expect, it } from "vitest";

const SRC = join(process.cwd(), "src");

function walk(dir: string): string[] {
  return readdirSync(dir, { withFileTypes: true }).flatMap((entry) => {
    const full = join(dir, entry.name);
    if (entry.isDirectory()) return walk(full);
    return /\.(ts|tsx)$/.test(entry.name) ? [full] : [];
  });
}

const sources = walk(SRC)
  .filter((file) => !/\.test\.(ts|tsx)$/.test(file))
  .filter((file) => !file.includes(`${join("src", "test")}`))
  .map((file) => ({
    path: relative(SRC, file),
    // Ignora comentários, para a documentação poder citar `fetch(` e `alert()`.
    text: readFileSync(file, "utf8")
      .replace(/\/\*[\s\S]*?\*\//g, "")
      .replace(/(^|[^:])\/\/.*$/gm, "$1"),
  }));

const offenders = (re: RegExp, allowed: string[] = []) =>
  sources
    .filter(({ path }) => !allowed.includes(path))
    .filter(({ text }) => re.test(text))
    .map(({ path }) => path);

describe("FRONT-018: window.fetch nunca é sobrescrito", () => {
  it("nenhum arquivo atribui a window.fetch / globalThis.fetch / self.fetch", () => {
    expect(offenders(/\b(?:window|globalThis|self)\.fetch\s*=(?!=)/)).toEqual(
      [],
    );
  });

  it("não existe mais o interceptor global nem o seu instalador", () => {
    expect(offenders(/installFetchInterceptor|fetchInterceptor/)).toEqual([]);
  });
});

describe("FRONT-009: transporte HTTP centralizado", () => {
  it("`fetch(` cru só no transporte (nenhuma Server Action faz chamadas externas)", () => {
    const allowed = [
      join("services", "http", "transport.ts"), // globalThis.fetch (único ponto do navegador)
    ];
    expect(offenders(/(?<![\w.])fetch\(|globalThis\.fetch\(/, allowed)).toEqual(
      [],
    );
  });

  it('serviços da API não repetem `credentials: "include"` (padrão do cliente)', () => {
    const services = sources.filter(
      ({ path }) =>
        path.startsWith(`services${"/"}`) &&
        !path.includes("http/") &&
        path !== join("services", "user", "authService.ts"),
    );
    const repeated = services
      .filter(({ text }) => /credentials:\s*"include"/.test(text))
      .map(({ path }) => path);
    expect(repeated).toEqual([]);
  });

  it("toda chamada de `apiFetch` de escrita vem de um serviço, nunca de um componente", () => {
    const components = sources.filter(
      ({ path }) => path.startsWith("components") || path.startsWith("app"),
    );
    expect(components.filter(({ text }) => /\bapiFetch\(/.test(text))).toEqual(
      [],
    );
  });
});

describe("FRONT-020: sem diálogos nativos", () => {
  it("nenhum alert(), confirm() ou prompt()", () => {
    expect(
      offenders(/(?<![\w.])(?:window\.)?(?:alert|confirm|prompt)\s*\(/),
    ).toEqual([]);
  });
});

describe("FRONT-027: downloads e Object URLs", () => {
  it("o clique de download vive só em fileDownload.ts", () => {
    expect(
      offenders(/createElement\(\s*["']a["']\s*\)/, [
        join("utils", "common", "fileDownload.ts"),
      ]),
    ).toEqual([]);
  });

  it("todo arquivo que cria Object URL também a revoga", () => {
    const unpaired = sources
      .filter(({ text }) => /createObjectURL\(/.test(text))
      .filter(({ text }) => !/revokeObjectURL\(/.test(text))
      .map(({ path }) => path);
    expect(unpaired).toEqual([]);
  });

  it("impressão (`.print()`) só em fileDownload.ts", () => {
    expect(
      offenders(/\.print\(\)/, [join("utils", "common", "fileDownload.ts")]),
    ).toEqual([]);
  });
});

describe("FRONT-010: supressões de dependência de hooks", () => {
  it("nenhuma supressão alega 'recriada a cada render' (as funções dos hooks são estáveis)", () => {
    const raw = walk(SRC)
      .filter((file) => !/\.test\./.test(file))
      .filter((file) =>
        /recreated on every render/i.test(readFileSync(file, "utf8")),
      )
      .map((file) => relative(SRC, file));
    expect(raw).toEqual([]);
  });
});

describe("diretivas do Next.js", () => {
  it('"use client"/"use server" é sempre a primeira instrução do arquivo (o build recusa o contrário)', () => {
    // Só `tsc` e o Vitest passam com a diretiva depois de um import; apenas `next build` quebra.
    const misplaced = walk(SRC)
      .filter((file) => !/\.test\./.test(file))
      .filter((file) => {
        const code = readFileSync(file, "utf8")
          .replace(/\/\*[\s\S]*?\*\//g, "")
          .replace(/^\s*\/\/.*$/gm, "")
          .trim();
        const mentions = /^\(?\s*["']use (client|server)["']\s*\)?;?\s*$/m.test(
          code,
        );
        const first = /^["']use (client|server)["']/.test(code);
        return mentions && !first;
      })
      .map((file) => relative(SRC, file));
    expect(misplaced).toEqual([]);
  });
});
