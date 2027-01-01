import { afterEach, describe, expect, it, vi } from "vitest";

// Identidade do build (Etapa 3 de GCS): o `buildId` do Next precisa ser o SHA do commit. Sem isso cada `next build`
// sorteia um id e o mesmo commit gera saídas diferentes, sem como ligar o que está no ar ao commit de origem.
async function buildId(env: Record<string, string>) {
  vi.resetModules();
  for (const nome of ["VERCEL_GIT_COMMIT_SHA", "GITHUB_SHA"]) {
    vi.stubEnv(nome, env[nome] ?? "");
  }
  const { default: config } = await import("../../next.config");
  return config.generateBuildId?.();
}

describe("next.config: generateBuildId", () => {
  afterEach(() => {
    vi.unstubAllEnvs();
  });

  it("usa o SHA do commit da Vercel", async () => {
    expect(await buildId({ VERCEL_GIT_COMMIT_SHA: "a".repeat(40) })).toBe(
      "a".repeat(40),
    );
  });

  it("usa o SHA do GitHub Actions quando não há o da Vercel", async () => {
    expect(await buildId({ GITHUB_SHA: "b".repeat(40) })).toBe("b".repeat(40));
  });

  it("a Vercel tem precedência sobre o GitHub Actions", async () => {
    expect(
      await buildId({
        VERCEL_GIT_COMMIT_SHA: "a".repeat(40),
        GITHUB_SHA: "b".repeat(40),
      }),
    ).toBe("a".repeat(40));
  });

  it("sem SHA (máquina local) devolve null e o Next sorteia o id", async () => {
    expect(await buildId({})).toBeNull();
  });
});
