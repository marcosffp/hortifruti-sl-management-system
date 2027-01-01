import { beforeEach, describe, expect, it, vi } from "vitest";
import { callUrl, jsonResponse, stubFetch } from "@/test/http";
import { getErrorMessage } from "@/types/common/errorType";
import {
  type TransactionRequest,
  transactionService,
} from "./transactionService";

const request: TransactionRequest = {
  document: "DOC-1",
  history: "Pix recebido",
  category: "VENDAS",
  transactionType: "CREDITO",
  transactionDate: "2026-12-10",
  amount: 150.5,
  codHistory: "001",
  batch: "001",
  sourceAgency: "001",
};

beforeEach(() => {
  vi.spyOn(console, "error").mockImplementation(() => {});
});

describe("transactionService.updateTransaction — PUT /transactions/{id} (TransactionRequest)", () => {
  it("envia o corpo do contrato, sem `bank` (o backend ignora o campo)", async () => {
    const fetchMock = stubFetch(async () =>
      jsonResponse({ id: 7, ...request, bank: "SICOOB" }),
    );

    await transactionService.updateTransaction(7, request);

    expect(callUrl(fetchMock, 0)).toBe("/api/transactions/7");
    const init = fetchMock.mock.calls[0][1] as RequestInit;
    expect(init.method).toBe("PUT");
    expect(init.credentials).toBe("include");
    const body = JSON.parse(init.body as string);
    expect(body).toEqual(request);
    expect(body).not.toHaveProperty("bank");
    expect(Object.keys(body).sort()).toEqual(
      [
        "amount",
        "batch",
        "category",
        "codHistory",
        "document",
        "history",
        "sourceAgency",
        "transactionDate",
        "transactionType",
      ].sort(),
    );
  });

  it("400: mostra a mensagem de validação do backend em vez de 'Erro ao atualizar transação: 400'", async () => {
    stubFetch(async () =>
      jsonResponse(
        {
          error: "Erro de validação",
          message: "document: não deve estar em branco",
        },
        400,
      ),
    );

    const error = await transactionService
      .updateTransaction(7, { ...request, document: "" })
      .catch((e) => e);

    expect(error.status).toBe(400);
    expect(getErrorMessage(error)).toBe("document: não deve estar em branco");
  });

  it("404 e 403 mantêm o status", async () => {
    stubFetch(async () =>
      jsonResponse({ message: "Transação não encontrada com o ID: 7" }, 404),
    );
    await expect(
      transactionService.updateTransaction(7, request),
    ).rejects.toMatchObject({ status: 404 });

    stubFetch(async () =>
      jsonResponse(
        { message: "Você não tem permissão para acessar este recurso." },
        403,
      ),
    );
    await expect(
      transactionService.updateTransaction(7, request),
    ).rejects.toMatchObject({ status: 403 });
  });

  it("500 sem corpo: texto de fallback com o status", async () => {
    stubFetch(async () => new Response(null, { status: 500 }));
    await expect(
      transactionService.updateTransaction(7, request),
    ).rejects.toThrow("Erro ao atualizar transação (HTTP 500)");
  });

  it("falha de rede em escrita: resultado incerto (a edição pode ter sido aplicada)", async () => {
    stubFetch(async () => {
      throw new TypeError("Failed to fetch");
    });
    const error = await transactionService
      .updateTransaction(7, request)
      .catch((e) => e);
    expect(getErrorMessage(error)).toMatch(/confirmar se a opera/i);
  });
});
