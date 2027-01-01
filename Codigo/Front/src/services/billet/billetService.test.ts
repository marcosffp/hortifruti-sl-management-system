import { beforeEach, describe, expect, it, vi } from "vitest";
import { callUrl, jsonResponse, stubFetch } from "@/test/http";
import { getErrorMessage } from "@/types/common/errorType";
import { isOutcomeUncertain } from "@/utils/common/httpError";
import { billetService } from "./billetService";

const pdf = () =>
  new Response(new Uint8Array([0x25, 0x50, 0x44, 0x46]), {
    status: 200,
    headers: { "Content-Type": "application/pdf" },
  });

beforeEach(() => {
  vi.spyOn(console, "error").mockImplementation(() => {});
});

describe("billetService.generateBillet — POST /billet/generate/{id} (emite boleto)", () => {
  it("usa POST com cookies e o número em query", async () => {
    const fetchMock = stubFetch(async () => pdf());

    const blob = await billetService.generateBillet(42, "SN-1");

    // `Blob` de jsdom e de Node diferem entre versões do Node: compara o conteúdo, não a classe.
    expect(blob.size).toBe(4);
    expect(blob.type).toBe("application/pdf");
    expect(callUrl(fetchMock, 0)).toBe("/api/billet/generate/42?number=SN-1");
    const init = fetchMock.mock.calls[0][1] as RequestInit;
    expect(init.method).toBe("POST");
    expect(init.credentials).toBe("include");
  });

  it("NUNCA emite por GET", async () => {
    const fetchMock = stubFetch(async () => pdf());

    await billetService.generateBillet(42, "SN-1", "2026-12-31");

    for (const [, init] of fetchMock.mock.calls) {
      expect(
        ((init as RequestInit | undefined)?.method ?? "GET").toUpperCase(),
      ).not.toBe("GET");
    }
  });

  it("codifica número e envia o vencimento opcional", async () => {
    const fetchMock = stubFetch(async () => pdf());

    await billetService.generateBillet(7, "SN 1&x=2", "2026-12-31");

    expect(callUrl(fetchMock, 0)).toBe(
      "/api/billet/generate/7?number=SN%201%26x%3D2&dueDate=2026-12-31",
    );
  });

  it("chama o backend UMA vez por emissão (sem repetição automática)", async () => {
    const fetchMock = stubFetch(async () => pdf());

    await billetService.generateBillet(7, "SN-1");

    expect(fetchMock).toHaveBeenCalledTimes(1);
  });

  it("400 (já gerado): mostra a mensagem do backend, não o JSON cru", async () => {
    stubFetch(async () =>
      jsonResponse(
        {
          error: "Erro de Agrupamento",
          message: "Boleto já foi gerado para este agrupamento (id 7).",
        },
        400,
      ),
    );

    const error = await billetService.generateBillet(7, "SN-1").catch((e) => e);

    expect(error.status).toBe(400);
    expect(error.message).toBe(
      "Boleto já foi gerado para este agrupamento (id 7).",
    );
    expect(error.message).not.toContain("{");
  });

  it("desfecho incerto: a mensagem longa que manda NÃO reemitir chega inteira ao usuário", async () => {
    const message =
      "Erro ao gerar o boleto: timeout. O resultado no Sicoob é incerto: uma nova emissão para este agrupamento ficará bloqueada até a conciliação automática confirmar o desfecho. " +
      "x".repeat(150);
    expect(message.length).toBeGreaterThan(300);
    stubFetch(async () => jsonResponse({ message }, 400));

    const error = await billetService.generateBillet(7, "SN-1").catch((e) => e);

    expect(error.message).toBe(message);
    expect(error.message).toContain("bloqueada até a conciliação");
  });

  it("405 (rota antiga por GET) e 403/500 mantêm o status", async () => {
    for (const status of [405, 403, 500]) {
      stubFetch(async () =>
        jsonResponse({ message: `falha ${status}` }, status),
      );
      await expect(
        billetService.generateBillet(7, "SN-1"),
      ).rejects.toMatchObject({ status });
    }
  });

  it("falha de rede: não vira sessão expirada nem é repetida", async () => {
    const fetchMock = stubFetch(async () => {
      throw new TypeError("Failed to fetch");
    });

    const error = await billetService.generateBillet(7, "SN-1").catch((e) => e);

    // Emissão de boleto sem resposta: pode ter sido emitido. Nunca "tente novamente".
    expect(isOutcomeUncertain(error)).toBe(true);
    expect(getErrorMessage(error)).toMatch(/confirmar se a opera/i);
    expect(getErrorMessage(error)).not.toMatch(/tente novamente/i);
    expect(fetchMock).toHaveBeenCalledTimes(1);
  });
});

describe("billetService.generateBillet — transição com backend ANTIGO (só GET)", () => {
  beforeEach(() => {
    // 401 -> o cliente tenta renovar a sessão e, sem sucesso, redireciona ao login.
    vi.stubGlobal("location", { href: "http://localhost/x", pathname: "/x" });
  });

  // Só as chamadas ao boleto: o cliente HTTP pode fazer um POST /auth/refresh num 401 (esperado).
  const methodsCalled = (fetchMock: ReturnType<typeof stubFetch>) =>
    fetchMock.mock.calls
      .filter(([url]) => String(url).includes("/billet/generate/"))
      .map(([, init]) => (init as RequestInit).method);

  it("POST com 405 (backend antigo): repete UMA vez como GET e entrega o PDF", async () => {
    const fetchMock = stubFetch(async (_url, init) =>
      (init as RequestInit).method === "POST"
        ? jsonResponse({ error: "Método não permitido" }, 405)
        : pdf(),
    );

    const blob = await billetService.generateBillet(42, "SN-1");

    expect(blob.size).toBe(4);
    expect(methodsCalled(fetchMock)).toEqual(["POST", "GET"]);
    expect(callUrl(fetchMock, 1)).toBe(callUrl(fetchMock, 0));
  });

  it("405 também no GET: erro com status e SÓ duas tentativas (sem laço)", async () => {
    const fetchMock = stubFetch(async () =>
      jsonResponse({ error: "Método não permitido" }, 405),
    );

    await expect(
      billetService.generateBillet(42, "SN-1"),
    ).rejects.toMatchObject({ status: 405 });
    expect(methodsCalled(fetchMock)).toEqual(["POST", "GET"]);
  });

  it.each([
    400, 401, 403, 404, 409, 500, 502, 503,
  ])("POST com %i NÃO cai para GET (pode ter emitido; nunca repetir)", async (status) => {
    const fetchMock = stubFetch(async () =>
      jsonResponse({ message: "falha" }, status),
    );

    await expect(
      billetService.generateBillet(42, "SN-1"),
    ).rejects.toMatchObject({ status });
    expect(methodsCalled(fetchMock)).toEqual(["POST"]);
  });

  it("falha de rede no POST NÃO cai para GET (resultado ambíguo)", async () => {
    const fetchMock = stubFetch(async () => {
      throw new TypeError("Failed to fetch");
    });

    await expect(billetService.generateBillet(42, "SN-1")).rejects.toThrow(
      "Failed to fetch",
    );
    expect(methodsCalled(fetchMock)).toEqual(["POST"]);
  });

  it("backend novo (POST ok): nenhuma chamada GET é feita", async () => {
    const fetchMock = stubFetch(async () => pdf());

    await billetService.generateBillet(42, "SN-1");

    expect(methodsCalled(fetchMock)).toEqual(["POST"]);
  });
});
