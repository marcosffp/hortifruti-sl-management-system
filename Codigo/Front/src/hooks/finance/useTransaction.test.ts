/**
 * FRONT-022 / FRONT-010: consultas "a última vence", loading por contador, cancelamento ao
 * desmontar e escritas que nunca são canceladas nem repetidas.
 */
import { act, renderHook, waitFor } from "@testing-library/react";
import { beforeEach, describe, expect, it, vi } from "vitest";
import type {
  TransactionRequest,
  TransactionResponse,
} from "@/services/finance/transactionService";
import { ApiTransportError, isAbortError } from "@/utils/common/httpError";
import { useTransaction } from "./useTransaction";

const svc = vi.hoisted(() => ({
  getAllTransactions: vi.fn(),
  getTotalRevenueForCurrentMonth: vi.fn(),
  getTotalExpensesForCurrentMonth: vi.fn(),
  getTotalBalanceForCurrentMonth: vi.fn(),
  getAllCategories: vi.fn(),
  updateTransaction: vi.fn(),
  deleteTransaction: vi.fn(),
  exportTransactionsAsExcel: vi.fn(),
  exportTransactionsComplete: vi.fn(),
}));
vi.mock("@/services/finance/transactionService", () => ({
  transactionService: svc,
}));

const files = vi.hoisted(() => ({ downloadBlob: vi.fn() }));
vi.mock("@/utils/common/fileDownload", async (importOriginal) => ({
  ...(await importOriginal<typeof import("@/utils/common/fileDownload")>()),
  downloadBlob: files.downloadBlob,
}));

function deferred<T>() {
  let resolve!: (value: T) => void;
  let reject!: (reason: unknown) => void;
  const promise = new Promise<T>((res, rej) => {
    resolve = res;
    reject = rej;
  });
  return { promise, resolve, reject };
}

const pageOf = (id: number) => ({
  content: [{ id } as TransactionResponse],
  totalPages: 1,
  totalElements: 1,
  size: 20,
  number: 0,
  first: true,
  last: true,
});

const request: TransactionRequest = {
  document: "",
  history: "h",
  category: "c",
  transactionType: "DEBITO",
  transactionDate: "2026-12-01",
  amount: 10,
  codHistory: "123",
  batch: "",
  sourceAgency: null,
};

beforeEach(() => {
  vi.spyOn(console, "error").mockImplementation(() => {});
});

describe("consultas: a última vence", () => {
  it("resposta ANTIGA chegando depois da nova nunca sobrescreve o resultado vigente", async () => {
    const first = deferred<ReturnType<typeof pageOf>>();
    const second = deferred<ReturnType<typeof pageOf>>();
    svc.getAllTransactions
      .mockReturnValueOnce(first.promise)
      .mockReturnValueOnce(second.promise);
    const { result } = renderHook(() => useTransaction());

    let a!: Promise<unknown>;
    let b!: Promise<unknown>;
    act(() => {
      a = result.current.getAllTransactions("ab").catch((e) => e);
      b = result.current.getAllTransactions("abc");
    });

    // A nova resolve primeiro; a antiga chega depois, tarde demais.
    await act(async () => {
      second.resolve(pageOf(2));
      await b;
    });
    await act(async () => {
      first.resolve(pageOf(1));
      await a;
    });

    expect(await b).toMatchObject({ content: [{ id: 2 }] });
    expect(isAbortError(await a)).toBe(true);
    expect(await a).not.toMatchObject({ content: [{ id: 1 }] });
  });

  it("a consulta anterior recebe o sinal de cancelamento assim que a nova começa", async () => {
    svc.getAllTransactions.mockReturnValue(new Promise(() => {}));
    const { result } = renderHook(() => useTransaction());

    act(() => {
      void result.current.getAllTransactions("a").catch(() => {});
      void result.current.getAllTransactions("ab").catch(() => {});
    });

    const firstSignal = svc.getAllTransactions.mock.calls[0][5] as AbortSignal;
    const secondSignal = svc.getAllTransactions.mock.calls[1][5] as AbortSignal;
    expect(firstSignal.aborted).toBe(true);
    expect(secondSignal.aborted).toBe(false);
  });

  it("mesmo que o serviço ignore o cancelamento e responda, o dado antigo é descartado", async () => {
    // Serviço "mal-comportado": não observa o sinal e resolve a resposta velha.
    const first = deferred<ReturnType<typeof pageOf>>();
    svc.getAllTransactions
      .mockReturnValueOnce(first.promise)
      .mockResolvedValueOnce(pageOf(2));
    const { result } = renderHook(() => useTransaction());

    let a!: Promise<unknown>;
    act(() => {
      a = result.current.getAllTransactions("a").catch((e) => e);
    });
    await act(async () => {
      await result.current.getAllTransactions("ab");
    });
    await act(async () => {
      first.resolve(pageOf(1));
      await a;
    });

    expect(isAbortError(await a)).toBe(true);
  });

  it("resposta que JÁ resolveu, mas é substituída antes de ser entregue, também é descartada", async () => {
    // Janela estreita: a promessa do serviço resolve, e antes de a continuação do hook rodar,
    // outra tarefa da mesma fila de microtarefas dispara a consulta nova.
    const gate = deferred<ReturnType<typeof pageOf>>();
    svc.getAllTransactions
      .mockReturnValueOnce(gate.promise)
      .mockResolvedValueOnce(pageOf(2));
    const { result } = renderHook(() => useTransaction());

    let a!: Promise<unknown>;
    act(() => {
      a = result.current.getAllTransactions("a").catch((e) => e);
    });
    // Registrado DEPOIS do tratador interno do hook: roda entre a resolução e a continuação.
    gate.promise.then(() => {
      void result.current.getAllTransactions("ab");
    });

    await act(async () => {
      gate.resolve(pageOf(1));
      await a;
    });

    const outcome = await a;
    expect(isAbortError(outcome)).toBe(true);
    expect(outcome).not.toMatchObject({ content: [{ id: 1 }] });
  });

  it("alteração rápida de filtros (5 consultas): só a última entrega dados", async () => {
    const gates = Array.from({ length: 5 }, () =>
      deferred<ReturnType<typeof pageOf>>(),
    );
    for (const gate of gates)
      svc.getAllTransactions.mockReturnValueOnce(gate.promise);
    const { result } = renderHook(() => useTransaction());

    const outcomes: Array<Promise<unknown>> = [];
    act(() => {
      for (let i = 0; i < 5; i++) {
        outcomes.push(
          result.current
            .getAllTransactions(`filtro-${i}`)
            .catch((e) => (isAbortError(e) ? "abortada" : e)),
        );
      }
    });
    // Respostas chegam em ordem inversa (a mais antiga por último).
    await act(async () => {
      for (let i = 4; i >= 0; i--) gates[i].resolve(pageOf(i));
      await Promise.all(outcomes);
    });

    const settled = await Promise.all(outcomes);
    expect(settled.slice(0, 4)).toEqual(Array(4).fill("abortada"));
    expect(settled[4]).toMatchObject({ content: [{ id: 4 }] });
  });

  it("consultas DIFERENTES (receita × despesa) não se cancelam", async () => {
    svc.getTotalRevenueForCurrentMonth.mockResolvedValue(100);
    svc.getTotalExpensesForCurrentMonth.mockResolvedValue(40);
    svc.getTotalBalanceForCurrentMonth.mockResolvedValue(60);
    const { result } = renderHook(() => useTransaction());

    let totals!: number[];
    await act(async () => {
      totals = (await Promise.all([
        result.current.getTotalRevenue("2026-12-01", "2026-12-17"),
        result.current.getTotalExpenses("2026-12-01", "2026-12-17"),
        result.current.getTotalBalance("2026-12-01", "2026-12-17"),
      ])) as number[];
    });

    expect(totals).toEqual([100, 40, 60]);
  });

  it("repassa período e sinal ao serviço", async () => {
    svc.getTotalRevenueForCurrentMonth.mockResolvedValue(1);
    const { result } = renderHook(() => useTransaction());

    await act(async () => {
      await result.current.getTotalRevenue("2026-12-01", "2026-12-17");
    });

    expect(svc.getTotalRevenueForCurrentMonth).toHaveBeenCalledWith(
      "2026-12-01",
      "2026-12-17",
      expect.any(AbortSignal),
    );
  });
});

describe("loading", () => {
  it("operações independentes: terminar uma não apaga o loading da outra", async () => {
    const list = deferred<ReturnType<typeof pageOf>>();
    const update = deferred<TransactionResponse>();
    svc.getAllTransactions.mockReturnValue(list.promise);
    svc.updateTransaction.mockReturnValue(update.promise);
    const { result } = renderHook(() => useTransaction());

    let listDone!: Promise<unknown>;
    let updateDone!: Promise<unknown>;
    act(() => {
      listDone = result.current.getAllTransactions();
      updateDone = result.current.updateTransaction(1, request);
    });
    expect(result.current.isLoading).toBe(true);
    expect(result.current.isFetching).toBe(true);
    expect(result.current.isMutating).toBe(true);

    await act(async () => {
      update.resolve({ id: 1 } as TransactionResponse);
      await updateDone;
    });
    // A escrita terminou, mas a consulta ainda está em andamento: o loading NÃO pode cair.
    expect(result.current.isMutating).toBe(false);
    expect(result.current.isFetching).toBe(true);
    expect(result.current.isLoading).toBe(true);

    await act(async () => {
      list.resolve(pageOf(1));
      await listDone;
    });
    expect(result.current.isLoading).toBe(false);
  });

  it("consulta cancelada por substituição não deixa o loading preso", async () => {
    const first = deferred<ReturnType<typeof pageOf>>();
    const second = deferred<ReturnType<typeof pageOf>>();
    svc.getAllTransactions
      .mockReturnValueOnce(first.promise)
      .mockReturnValueOnce(second.promise);
    const { result } = renderHook(() => useTransaction());

    let a!: Promise<unknown>;
    let b!: Promise<unknown>;
    act(() => {
      a = result.current.getAllTransactions("a").catch(() => {});
      b = result.current.getAllTransactions("ab");
    });
    await act(async () => {
      second.resolve(pageOf(2));
      first.resolve(pageOf(1));
      await Promise.all([a, b]);
    });

    expect(result.current.isLoading).toBe(false);
  });

  it("erro seguido de sucesso: o erro some e o loading volta a false", async () => {
    svc.getAllTransactions
      .mockRejectedValueOnce(new Error("HTTP 500"))
      .mockResolvedValueOnce(pageOf(1));
    const { result } = renderHook(() => useTransaction());

    await act(async () => {
      await result.current.getAllTransactions().catch(() => {});
    });
    expect(result.current.error).toBe("HTTP 500");
    expect(result.current.isLoading).toBe(false);

    await act(async () => {
      await result.current.getAllTransactions();
    });
    expect(result.current.error).toBeNull();
    expect(result.current.isLoading).toBe(false);
  });

  it("consulta SUBSTITUÍDA que falha não escreve erro (o erro é do que não vigora mais)", async () => {
    const first = deferred<ReturnType<typeof pageOf>>();
    svc.getAllTransactions
      .mockReturnValueOnce(first.promise)
      .mockResolvedValueOnce(pageOf(2));
    const { result } = renderHook(() => useTransaction());

    let a!: Promise<unknown>;
    act(() => {
      a = result.current.getAllTransactions("a").catch(() => {});
    });
    await act(async () => {
      await result.current.getAllTransactions("ab");
    });
    await act(async () => {
      first.reject(new Error("HTTP 500 da consulta velha"));
      await a;
    });

    expect(result.current.error).toBeNull();
  });
});

describe("ciclo de vida", () => {
  it("desmontar cancela as consultas em andamento", async () => {
    svc.getAllTransactions.mockReturnValue(new Promise(() => {}));
    svc.getAllCategories.mockReturnValue(new Promise(() => {}));
    const { result, unmount } = renderHook(() => useTransaction());

    act(() => {
      void result.current.getAllTransactions().catch(() => {});
      void result.current.getAllCategories().catch(() => {});
    });
    const listSignal = svc.getAllTransactions.mock.calls[0][5] as AbortSignal;
    const categoriesSignal = svc.getAllCategories.mock
      .calls[0][0] as AbortSignal;
    expect(listSignal.aborted).toBe(false);
    expect(categoriesSignal.aborted).toBe(false);

    unmount();

    expect(listSignal.aborted).toBe(true);
    expect(categoriesSignal.aborted).toBe(true);
  });

  it("desmontar NÃO cancela escrita já enviada: ela segue até o fim", async () => {
    const update = deferred<TransactionResponse>();
    svc.updateTransaction.mockReturnValue(update.promise);
    const { result, unmount } = renderHook(() => useTransaction());

    let done!: Promise<unknown>;
    act(() => {
      done = result.current.updateTransaction(7, request);
    });
    // `updateTransaction` não recebe sinal algum: não há como cancelá-la.
    expect(svc.updateTransaction).toHaveBeenCalledWith(7, request);
    unmount();

    update.resolve({ id: 7 } as TransactionResponse);
    await expect(done).resolves.toMatchObject({ id: 7 });
  });

  it("funções têm identidade estável entre renderizações (seguras em dependências de efeito)", () => {
    const { result, rerender } = renderHook(() => useTransaction());
    const before = { ...result.current };

    rerender();
    rerender();

    for (const key of [
      "getAllTransactions",
      "getTotalRevenue",
      "getTotalExpenses",
      "getTotalBalance",
      "getAllCategories",
      "updateTransaction",
      "deleteTransaction",
      "exportTransactionsAsExcel",
      "exportTransactionsComplete",
    ] as const) {
      expect(result.current[key]).toBe(before[key]);
    }
  });

  it("mudar o estado interno (loading) não recria as funções", async () => {
    svc.getAllCategories.mockResolvedValue(["a"]);
    const { result } = renderHook(() => useTransaction());
    const stable = result.current.getAllTransactions;

    await act(async () => {
      await result.current.getAllCategories();
    });

    expect(result.current.getAllTransactions).toBe(stable);
  });
});

describe("escritas com resposta incerta", () => {
  it("timeout/rede em escrita: mensagem pede verificação, não repetição, e há UMA chamada", async () => {
    svc.updateTransaction.mockRejectedValue(
      new ApiTransportError("timeout", "PUT"),
    );
    const { result } = renderHook(() => useTransaction());

    await act(async () => {
      await result.current.updateTransaction(7, request).catch(() => {});
    });

    expect(result.current.error).toMatch(/confirmar se a opera/i);
    expect(result.current.error).not.toMatch(/tente novamente/i);
    expect(svc.updateTransaction).toHaveBeenCalledTimes(1);
    expect(result.current.isLoading).toBe(false);
  });

  it("erro HTTP de escrita mostra a mensagem do backend (não é 'incerto')", async () => {
    svc.deleteTransaction.mockRejectedValue(new Error("Lançamento não existe"));
    const { result } = renderHook(() => useTransaction());

    await act(async () => {
      await result.current.deleteTransaction(1).catch(() => {});
    });

    expect(result.current.error).toBe("Lançamento não existe");
  });
});

describe("exportações", () => {
  it("baixa o arquivo com nome e MIME corretos e devolve o blob", async () => {
    const blob = new Blob(["x"]);
    svc.exportTransactionsAsExcel.mockResolvedValue(blob);
    svc.exportTransactionsComplete.mockResolvedValue(blob);
    const { result } = renderHook(() => useTransaction());

    await act(async () => {
      await result.current.exportTransactionsAsExcel(
        "2026-12-01",
        "2026-12-17",
      );
      await result.current.exportTransactionsComplete(
        "2026-12-01",
        "2026-12-17",
      );
    });

    expect(files.downloadBlob).toHaveBeenNthCalledWith(
      1,
      blob,
      "HORTIFRUTI_SANTA_LUZIA_2026-12-01_a_2026-12-17.xlsx",
      { mimeType: expect.stringContaining("spreadsheetml") },
    );
    expect(files.downloadBlob).toHaveBeenNthCalledWith(
      2,
      blob,
      "Relatorio-Hortifruti-Santa-Luzia-2026-12-01_a_2026-12-17.zip",
      { mimeType: "application/zip" },
    );
  });

  it("falha na exportação não baixa nada e expõe o erro", async () => {
    svc.exportTransactionsAsExcel.mockRejectedValue(new Error("HTTP 500"));
    const { result } = renderHook(() => useTransaction());

    await act(async () => {
      await result.current
        .exportTransactionsAsExcel("2026-12-01", "2026-12-17")
        .catch(() => {});
    });
    await waitFor(() => expect(result.current.error).toBe("HTTP 500"));

    expect(files.downloadBlob).not.toHaveBeenCalled();
  });
});
