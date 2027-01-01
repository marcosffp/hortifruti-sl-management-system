import { existsSync, readdirSync, readFileSync, statSync } from "node:fs";
import { join } from "node:path";
import { describe, expect, it } from "vitest";

/**
 * Guarda de deriva de contrato: toda chamada HTTP dos serviços do frontend precisa existir, com o
 * MESMO verbo e caminho, em algum controller do backend (Codigo/Back). Ele não compara corpos nem
 * parâmetros — só impede o erro mais barato e mais caro de ter: chamar rota que não existe ou com
 * método errado (foi o que escondeu `/acesso`, `/notifications/test` e `/grouped-products`).
 *
 * Roda no checkout completo do repositório (CI e local). Sem a pasta do backend, é ignorado.
 */

const FRONT_ROOT = join(__dirname, "..", "..");
const BACK_CONTROLLERS = join(FRONT_ROOT, "..", "Back", "src", "main", "java");
const hasBackend = existsSync(BACK_CONTROLLERS);

function walk(dir: string, accept: (file: string) => boolean): string[] {
  return readdirSync(dir).flatMap((name) => {
    const full = join(dir, name);
    if (statSync(full).isDirectory()) return walk(full, accept);
    return accept(full) ? [full] : [];
  });
}

const normalizePath = (path: string) =>
  (path.replace(/\{[^}]*\}/g, "{}").replace(/\/+$/, "") || "/").replace(
    /\/{2,}/g,
    "/",
  );

interface Route {
  verb: string;
  path: string;
  source: string;
}

function balancedArgs(source: string, openIndex: number): string {
  let depth = 0;
  for (let i = openIndex; i < source.length; i++) {
    if (source[i] === "(") depth++;
    else if (source[i] === ")" && --depth === 0) {
      return source.slice(openIndex + 1, i);
    }
  }
  return "";
}

function backendRoutes(): Route[] {
  const files = walk(BACK_CONTROLLERS, (f) => /Controller\.java$/.test(f));
  const routes: Route[] = [];
  for (const file of files) {
    const source = readFileSync(file, "utf8");
    const base =
      /@RequestMapping\(\s*(?:value\s*=\s*)?"([^"]*)"/.exec(source)?.[1] ?? "";
    const mapping = /@(Get|Post|Put|Patch|Delete)Mapping\b/g;
    for (let m = mapping.exec(source); m; m = mapping.exec(source)) {
      const afterName = m.index + m[0].length;
      const args =
        source[afterName] === "(" ? balancedArgs(source, afterName) : "";
      const path =
        /^(?:\s*(?:value|path)\s*=\s*)?\s*"([^"]*)"/.exec(args)?.[1] ?? "";
      routes.push({
        verb: m[1].toUpperCase(),
        path: normalizePath(`${base}${path}`),
        source: file.split("/").pop() ?? file,
      });
    }
  }
  return routes;
}

interface FrontCall {
  verb: string;
  path: string;
  where: string;
}

function resolveTemplate(
  template: string,
  fileSource: string,
  before: string,
): string {
  let text = template;
  // Constantes/variáveis locais usadas como prefixo ou como a URL inteira.
  const lookup = (name: string): string | null => {
    const re = new RegExp(
      `(?:const|let)\\s+${name}\\s*=\\s*([\`"][^;]*?[\`"])\\s*;`,
      "gs",
    );
    let found: string | null = null;
    for (let r = re.exec(before); r; r = re.exec(before)) found = r[1];
    if (found) return found;
    const top = new RegExp(
      `(?:const|let)\\s+${name}\\s*=\\s*([\`"][^;]*?[\`"])\\s*;`,
      "s",
    ).exec(fileSource);
    return top ? top[1] : null;
  };
  for (let i = 0; i < 4; i++) {
    text = text.replace(
      /\$\{(BASE_PATH|DISPOSITIVOS_PATH)\}/g,
      (_m, name: string) => {
        const value = lookup(name);
        return value ? value.slice(1, -1) : "{}";
      },
    );
  }
  return text;
}

function frontCalls(): FrontCall[] {
  const files = walk(
    join(FRONT_ROOT, "src", "services"),
    (f) => /\.ts$/.test(f) && !/\.test\./.test(f),
  );
  files.push(
    join(FRONT_ROOT, "src", "hooks", "realtime", "useRealtimeSocket.ts"),
  );
  const calls: FrontCall[] = [];

  for (const file of files) {
    const source = readFileSync(file, "utf8");
    const re = /\b(?:apiFetch|fetch(?:WithAuth)?)\(/g;
    for (let m = re.exec(source); m; m = re.exec(source)) {
      const args = balancedArgs(source, m.index + m[0].length - 1);
      const verb = /method:\s*"(\w+)"/.exec(args)?.[1]?.toUpperCase() ?? "GET";
      const before = source.slice(0, m.index);
      const first = /^\s*(`[^`]*`|"[^"]*"|[A-Za-z_][\w.]*)/.exec(args)?.[1];
      if (!first) continue;

      let expression = first;
      if (!/^[`"]/.test(first)) {
        const assigned = new RegExp(
          `(?:const|let)\\s+${first}\\s*=\\s*(\`[^\`]*\`|"[^"]*")`,
          "g",
        );
        let last: string | null = null;
        for (let a = assigned.exec(before); a; a = assigned.exec(before))
          last = a[1];
        if (!last) {
          const top = new RegExp(
            `(?:const|let)\\s+${first}\\s*=\\s*(\`[^\`]*\`|"[^"]*")`,
          ).exec(source);
          last = top ? top[1] : null;
        }
        if (!last) continue;
        expression = last;
      }

      let path = resolveTemplate(expression.slice(1, -1), source, before)
        .replace(/\$\{API_BASE_URL_WITH_API_PREFIX\}/g, "/api")
        .replace(/\$\{(?:this\.)?(?:baseURL|API_BASE_URL|API_URL)\}/g, "");
      if (/^https?:\/\//.test(path)) continue; // serviços externos (ViaCEP)
      // `${queryString ? `?${queryString}` : ""}`: o template aninhado trunca o texto no 2º acento grave.
      path = path.replace(/\$\{\s*(?:queryString|query|params)\b[\s\S]*$/, "");
      path = path.replace(/\?[\s\S]*$/, "").replace(/\$\{[^}]*\}/g, "{}");
      calls.push({
        verb,
        path: normalizePath(path),
        where: `${file.split("/src/")[1]}`,
      });
    }
  }
  return calls;
}

/**
 * Exceções TEMPORÁRIAS de transição (backend antigo × frontend novo). Cada uma só é aceita enquanto
 * o código que a justifica existir (verificado abaixo), para não virar brecha permanente.
 */
const LEGACY_EXCEPTIONS: Array<{
  call: string;
  marker: { file: string; text: string };
}> = [
  {
    call: "GET /billet/generate/{}",
    marker: {
      file: join("src", "services", "billet", "billetService.ts"),
      text: "LEGACY_GET_FALLBACK_ON_405 = true",
    },
  },
];

describe.skipIf(!hasBackend)(
  "contratos HTTP: frontend × controllers do backend",
  () => {
    const routes = hasBackend ? backendRoutes() : [];
    const calls = hasBackend ? frontCalls() : [];
    const known = new Set(routes.map((r) => `${r.verb} ${r.path}`));

    it("o levantamento encontra rotas e chamadas (guarda contra regex quebrada)", () => {
      expect(routes.length).toBeGreaterThan(100);
      expect(calls.length).toBeGreaterThan(80);
      expect(known.has("POST /auth")).toBe(true);
      expect(known.has("PUT /users")).toBe(true);
    });

    it("toda chamada do frontend tem verbo e caminho existentes no backend", () => {
      const missing = calls
        .filter((c) => !known.has(`${c.verb} ${c.path}`))
        .filter(
          (c) =>
            !LEGACY_EXCEPTIONS.some((e) => e.call === `${c.verb} ${c.path}`),
        )
        .map((c) => `${c.verb} ${c.path}  (${c.where})`);

      expect(missing).toEqual([]);
    });

    it("cada exceção de transição só vale enquanto o fallback que a justifica existir", () => {
      for (const exception of LEGACY_EXCEPTIONS) {
        const source = readFileSync(
          join(FRONT_ROOT, exception.marker.file),
          "utf8",
        );
        expect(
          source,
          `${exception.call} sem o código de transição: remova a exceção`,
        ).toContain(exception.marker.text);
      }
    });

    it("o backend ATUAL não serve GET /billet/generate (a exceção é só para backend antigo)", () => {
      expect(known.has("GET /billet/generate/{}")).toBe(false);
      expect(known.has("POST /billet/generate/{}")).toBe(true);
    });

    it.each([
      "POST /billet/cancel/{}",
      "PATCH /billet/mark-paid/{}",
      "PATCH /combined-scores/confirm-payment/{}",
      "POST /invoices/{}/annul",
      "PUT /users",
    ])("a rota %s existe no backend com esse verbo", (route) => {
      expect(known.has(route)).toBe(true);
    });
  },
);
