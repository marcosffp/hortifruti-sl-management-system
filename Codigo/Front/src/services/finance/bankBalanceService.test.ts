import { afterEach, describe, expect, it, vi } from "vitest";
import { jsonResponse, stubFetch } from "@/test/http";
import { bankBalanceService } from "./bankBalanceService";

afterEach(() => vi.unstubAllGlobals());

describe("bankBalanceService — contrato da resposta", () => {
  it("resposta válida é devolvida", async () => {
    const body = {
      saldoDisponivel: 10.5,
      detalhado: true,
      consultadoEm: "2026-12-18T10:00:00",
    };
    stubFetch(async () => jsonResponse(body));
    expect(await bankBalanceService.getSaldoDisponivel()).toEqual(body);
  });

  it.each([
    [[]],
    [{}],
    [null],
    [{ saldoDisponivel: "10" }],
    [{ saldoDisponivel: Number.NaN }],
    ["texto"],
  ])("2xx fora do contrato %j vira erro tratável (antes derrubava a página inteira)", async (body) => {
    stubFetch(async () => jsonResponse(body));
    await expect(bankBalanceService.getSaldoDisponivel()).rejects.toMatchObject(
      {
        name: "InvalidResponseError",
      },
    );
  });
});
