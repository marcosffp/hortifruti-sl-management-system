import { beforeEach, describe, expect, it, vi } from "vitest";
import { callUrl, jsonResponse, stubFetch } from "@/test/http";
import { combinedScoreService } from "./combinedScoreService";

beforeEach(() => {
  vi.spyOn(console, "error").mockImplementation(() => {});
});

describe("combinedScoreService.fetchCombinedScores — GET /combined-scores (Page<CombinedScoreResponse>)", () => {
  it("pagina com page/size/clientId e entrega o campo `yourNumber` do backend", async () => {
    const fetchMock = stubFetch(async () =>
      jsonResponse({
        content: [
          {
            id: 5,
            clientId: 3,
            totalValue: 10,
            dueDate: null,
            confirmedAt: "2026-12-01",
            status: "PENDENTE",
            hasBillet: false,
            hasInvoice: false,
            yourNumber: "AG-5",
            invoiceRef: null,
            periodStart: null,
            periodEnd: null,
          },
        ],
        page: { number: 1, size: 20, totalElements: 41, totalPages: 3 },
      }),
    );

    const page = await combinedScoreService.fetchCombinedScores(3, 1, 20);

    expect(callUrl(fetchMock, 0)).toBe(
      "/api/combined-scores?page=1&size=20&clientId=3",
    );
    expect(page.content[0].yourNumber).toBe("AG-5");
    expect(page).toMatchObject({
      totalElements: 41,
      totalPages: 3,
      number: 1,
      size: 20,
      first: false,
      last: false,
    });
  });

  it("aceita `yourNumber` nulo e página vazia", async () => {
    stubFetch(async () =>
      jsonResponse({
        content: [{ id: 1, yourNumber: null }],
        page: { number: 0, size: 20, totalElements: 1, totalPages: 1 },
      }),
    );
    const page = await combinedScoreService.fetchCombinedScores();
    expect(page.content[0].yourNumber).toBeNull();
    expect(page.first).toBe(true);
    expect(page.last).toBe(true);
  });
});

describe("combinedScoreService.cancelGrouping — DELETE /combined-scores/{id}", () => {
  it("usa DELETE e devolve `message`", async () => {
    const fetchMock = stubFetch(async () =>
      jsonResponse({ message: "Agrupamento cancelado" }),
    );
    expect(await combinedScoreService.cancelGrouping(9)).toBe(
      "Agrupamento cancelado",
    );
    expect(callUrl(fetchMock, 0)).toBe("/api/combined-scores/9");
    expect((fetchMock.mock.calls[0][1] as RequestInit).method).toBe("DELETE");
  });

  it("409/400 de regra de negócio: a mensagem do backend chega ao usuário", async () => {
    stubFetch(async () =>
      jsonResponse(
        {
          error: "Conflito",
          message: "Não é possível cancelar: existe nota fiscal emitida.",
        },
        409,
      ),
    );
    await expect(combinedScoreService.cancelGrouping(9)).rejects.toMatchObject({
      status: 409,
      message: "Não é possível cancelar: existe nota fiscal emitida.",
    });
  });
});
