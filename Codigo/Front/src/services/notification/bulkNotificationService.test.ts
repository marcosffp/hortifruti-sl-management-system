import { beforeEach, describe, expect, it, vi } from "vitest";
import { callUrl, jsonResponse, stubFetch } from "@/test/http";
import { bulkNotificationService } from "./bulkNotificationService";

beforeEach(() => {
  // 401 faz o cliente HTTP tentar renovar a sessão e, sem sucesso, redirecionar ao login.
  vi.stubGlobal("location", { href: "http://localhost/x", pathname: "/x" });
  vi.spyOn(console, "error").mockImplementation(() => {});
});

describe("bulkNotificationService.getAccountingRecipients — GET /api/notifications/accounting/recipients", () => {
  it("200 com lista: devolve os e-mails (GET com cookies)", async () => {
    const fetchMock = stubFetch(async () =>
      jsonResponse(["a@contab.com", "b@contab.com"]),
    );

    expect(await bulkNotificationService.getAccountingRecipients()).toEqual([
      "a@contab.com",
      "b@contab.com",
    ]);
    expect(callUrl(fetchMock, 0)).toBe(
      "/api/api/notifications/accounting/recipients",
    );
    const init = fetchMock.mock.calls[0][1] as RequestInit;
    expect(init.method).toBe("GET");
    expect(init.credentials).toBe("include");
  });

  it("200 com lista VAZIA: é a única situação em que devolve []", async () => {
    stubFetch(async () => jsonResponse([]));
    expect(await bulkNotificationService.getAccountingRecipients()).toEqual([]);
  });

  it.each([
    [401, "Autenticação necessária. Faça login para continuar."],
    [403, "Você não tem permissão para acessar este recurso."],
    [500, "Erro inesperado."],
    [503, "Serviço indisponível."],
  ])("%i NÃO vira lista vazia: lança com status e mensagem", async (status, message) => {
    stubFetch(async () => jsonResponse({ error: "x", message }, status));

    const error = await bulkNotificationService
      .getAccountingRecipients()
      .catch((e) => e);

    expect(error).toMatchObject({ status, message });
  });

  it("falha sem corpo: lança com o status no texto", async () => {
    stubFetch(async () => new Response(null, { status: 502 }));
    await expect(
      bulkNotificationService.getAccountingRecipients(),
    ).rejects.toThrow(
      "Erro ao buscar destinatários da contabilidade (HTTP 502)",
    );
  });

  it("falha de rede é propagada (não vira lista vazia)", async () => {
    stubFetch(async () => {
      throw new TypeError("Failed to fetch");
    });
    await expect(
      bulkNotificationService.getAccountingRecipients(),
    ).rejects.toThrow("Failed to fetch");
  });

  it.each([
    {},
    null,
    "a@b.com",
    [1, 2],
    ["a@b.com", null],
  ])("corpo inesperado %j: lança em vez de assumir lista vazia", async (body) => {
    stubFetch(async () => jsonResponse(body));
    await expect(
      bulkNotificationService.getAccountingRecipients(),
    ).rejects.toThrow(/inesperada/i);
  });
});
