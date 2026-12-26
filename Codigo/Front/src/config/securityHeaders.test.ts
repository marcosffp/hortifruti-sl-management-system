import { createHash } from "node:crypto";
import { describe, expect, it } from "vitest";
import { buildCsp, staticSecurityHeaders } from "./securityHeaders";

const directives = (csp: string) =>
  Object.fromEntries(
    csp.split("; ").map((d) => {
      const [name, ...values] = d.split(" ");
      return [name, values];
    }),
  );

describe("buildCsp", () => {
  const csp = directives(buildCsp({ nonce: "abc123" }));

  it("define todas as diretivas de contenção exigidas", () => {
    for (const name of [
      "default-src",
      "script-src",
      "style-src-elem",
      "style-src-attr",
      "img-src",
      "connect-src",
      "font-src",
      "worker-src",
      "frame-src",
      "object-src",
      "base-uri",
      "form-action",
      "frame-ancestors",
    ]) {
      expect(csp[name], name).toBeDefined();
    }
    expect(csp["object-src"]).toEqual(["'none'"]);
    expect(csp["frame-ancestors"]).toEqual(["'none'"]);
    expect(csp["base-uri"]).toEqual(["'self'"]);
    expect(csp["form-action"]).toEqual(["'self'"]);
    expect(csp["default-src"]).toEqual(["'self'"]);
  });

  it("scripts: nonce + strict-dynamic, sem unsafe-inline nem unsafe-eval em produção", () => {
    expect(csp["script-src"]).toEqual([
      "'self'",
      "'nonce-abc123'",
      "'strict-dynamic'",
    ]);
  });

  it("unsafe-eval só existe em desenvolvimento", () => {
    const dev = directives(buildCsp({ nonce: "n", isDev: true }));
    expect(dev["script-src"]).toContain("'unsafe-eval'");
  });

  it("nenhuma diretiva usa curinga total e NENHUMA usa unsafe-inline", () => {
    for (const [name, values] of Object.entries(csp)) {
      expect(values, name).not.toContain("*");
      expect(values, name).not.toContain("http:");
      expect(values, name).not.toContain("https:");
      expect(values, name).not.toContain("'unsafe-inline'");
    }
  });

  it('style-src-attr: só os hashes dos dois style="" do next/image (unsafe-hashes)', () => {
    const sha = (text: string) =>
      `'sha256-${createHash("sha256").update(text).digest("base64")}'`;
    expect(csp["style-src-attr"]).toEqual([
      "'unsafe-hashes'",
      sha("color:transparent"),
      sha(
        "position:absolute;height:100%;width:100%;left:0;top:0;right:0;bottom:0;color:transparent",
      ),
    ]);
  });

  it("FRONT-006: tiles do OpenStreetMap são liberados em img-src, e só eles", () => {
    expect(csp["img-src"]).toContain("https://*.tile.openstreetmap.org");
    expect(csp["img-src"]).not.toContain("https://*.openstreetmap.org");
    expect(csp["img-src"]).toEqual([
      "'self'",
      "data:",
      "blob:",
      "https://*.tile.openstreetmap.org",
    ]);
  });

  it("não libera mais o CDN do jsdelivr (bootstrap-icons sem uso)", () => {
    expect(buildCsp({ nonce: "n" })).not.toContain("jsdelivr");
  });

  it("fontes são self-hosted (next/font): nenhuma origem do Google Fonts na CSP", () => {
    const d = directives(buildCsp({ nonce: "n" }));
    expect(d["font-src"]).toEqual(["'self'"]);
    expect(d["style-src-elem"]).toEqual(["'self'"]);
    expect(buildCsp({ nonce: "n" })).not.toContain("gstatic");
    expect(buildCsp({ nonce: "n" })).not.toContain("fonts.googleapis");
  });

  it("serviços chamados só pelo servidor (Google Places, OSRM) não entram na CSP", () => {
    const text = buildCsp({ nonce: "n" });
    expect(text).not.toContain("googleapis.com/maps");
    expect(text).not.toContain("maps.googleapis.com");
    expect(text).not.toContain("osrm");
  });

  it("connect-src: API relativa fica só em 'self'; absoluta e WebSocket entram", () => {
    expect(
      directives(buildCsp({ nonce: "n", apiUrl: "/api" }))["connect-src"],
    ).toEqual(["'self'", "https://viacep.com.br"]);

    expect(
      directives(
        buildCsp({
          nonce: "n",
          apiUrl: "https://api.exemplo.invalid",
          wsUrl: "wss://ws.exemplo.invalid",
        }),
      )["connect-src"],
    ).toEqual([
      "'self'",
      "https://viacep.com.br",
      "https://api.exemplo.invalid",
      "wss://ws.exemplo.invalid",
    ]);
  });
});

describe("staticSecurityHeaders", () => {
  const byKey = Object.fromEntries(
    staticSecurityHeaders.map((h) => [h.key, h.value]),
  );

  it("HSTS, nosniff, anti-framing e Referrer-Policy", () => {
    expect(byKey["Strict-Transport-Security"]).toMatch(/max-age=\d{8,}/);
    expect(byKey["Strict-Transport-Security"]).toContain("includeSubDomains");
    expect(byKey["X-Content-Type-Options"]).toBe("nosniff");
    expect(byKey["X-Frame-Options"]).toBe("DENY");
    expect(byKey["Referrer-Policy"]).toBe("strict-origin-when-cross-origin");
  });

  it("Permissions-Policy: câmera só na própria origem; o resto desligado", () => {
    const policy = byKey["Permissions-Policy"];
    expect(policy).toContain("camera=(self)");
    expect(policy).toContain("microphone=()");
    expect(policy).toContain("geolocation=()");
  });

  it("não define CSP aqui (ela é por requisição, com nonce, em proxy.ts)", () => {
    expect(byKey["Content-Security-Policy"]).toBeUndefined();
  });
});
