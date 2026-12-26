/**
 * FRONT-010: hooks com funções estáveis (sem consultas repetidas por dependência instável),
 * loading por contador e consultas que não sobrescrevem dados mais recentes.
 */
import { act, renderHook } from "@testing-library/react";
import { useEffect } from "react";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { useCombinedScores } from "@/components/modules/purchase/combined-scores/useCombinedScores";
import { useBillet } from "../billet/useBillet";
import { useInvoice } from "../invoice/useInvoice";
import { useOperationTracker } from "../operation/useOperationTracker";

const billets = vi.hoisted(() => ({
  getOpenBillets: vi.fn(),
  fetchBilletInfo: vi.fn(),
}));
vi.mock("@/services/billet/billetService", () => ({ billetService: billets }));

const invoices = vi.hoisted(() => ({
  getOpenInvoiceOnly: vi.fn(),
  downloadDanfe: vi.fn(),
}));
vi.mock("@/services/invoice/invoiceService", () => ({
  invoiceService: invoices,
}));

const scoresSvc = vi.hoisted(() => ({ fetchCombinedScores: vi.fn() }));
vi.mock("@/services/purchase/combinedScoreService", () => ({
  combinedScoreService: scoresSvc,
}));
vi.mock("@/utils/common/toastUtils", () => ({ showError: vi.fn() }));

function deferred<T>() {
  let resolve!: (value: T) => void;
  let reject!: (reason: unknown) => void;
  const promise = new Promise<T>((res, rej) => {
    resolve = res;
    reject = rej;
  });
  return { promise, resolve, reject };
}

beforeEach(() => {
  vi.spyOn(console, "error").mockImplementation(() => {});
});

describe("useOperationTracker", () => {
  it("`track` tem identidade estável mesmo com o estado mudando", async () => {
    const { result } = renderHook(() => useOperationTracker());
    const track = result.current.track;

    await act(async () => {
      await result.current.track(async () => 1);
    });

    expect(result.current.track).toBe(track);
  });

  it("duas operações simultâneas: o loading só cai quando AMBAS terminam", async () => {
    const a = deferred<number>();
    const b = deferred<number>();
    const { result } = renderHook(() => useOperationTracker());

    let pa!: Promise<number>;
    let pb!: Promise<number>;
    act(() => {
      pa = result.current.track(() => a.promise);
      pb = result.current.track(() => b.promise);
    });
    expect(result.current.isLoading).toBe(true);

    await act(async () => {
      a.resolve(1);
      await pa;
    });
    expect(result.current.isLoading).toBe(true); // b ainda em andamento

    await act(async () => {
      b.resolve(2);
      await pb;
    });
    expect(result.current.isLoading).toBe(false);
  });

  it("erro seguido de sucesso: erro limpo e loading estável (nunca negativo)", async () => {
    const { result } = renderHook(() => useOperationTracker());

    await act(async () => {
      await result.current
        .track(async () => {
          throw new Error("HTTP 500");
        })
        .catch(() => {});
    });
    expect(result.current.error).toBe("HTTP 500");
    expect(result.current.isLoading).toBe(false);

    await act(async () => {
      await result.current.track(async () => "ok");
    });
    expect(result.current.error).toBeNull();
    expect(result.current.isLoading).toBe(false);
  });

  it("cancelamento intencional não vira mensagem de erro", async () => {
    const { result } = renderHook(() => useOperationTracker());

    await act(async () => {
      await result.current
        .track(async () => {
          throw new DOMException("cancelada", "AbortError");
        })
        .catch(() => {});
    });

    expect(result.current.error).toBeNull();
  });
});

describe("useBillet / useInvoice: funções estáveis = sem consultas repetidas", () => {
  it("useBillet: efeito que depende de getOpenBillets roda UMA vez em várias renderizações", async () => {
    billets.getOpenBillets.mockResolvedValue([]);
    const { rerender } = renderHook(() => {
      const { getOpenBillets } = useBillet();
      useEffect(() => {
        void getOpenBillets();
      }, [getOpenBillets]);
    });

    await act(async () => {});
    rerender();
    rerender();
    await act(async () => {});

    // Antes: a função era recriada a cada render; com a dependência completa o efeito rodaria sempre.
    expect(billets.getOpenBillets).toHaveBeenCalledTimes(1);
  });

  it("useInvoice: idem para getOpenInvoiceOnly", async () => {
    invoices.getOpenInvoiceOnly.mockResolvedValue([]);
    const { rerender } = renderHook(() => {
      const { getOpenInvoiceOnly } = useInvoice();
      useEffect(() => {
        void getOpenInvoiceOnly();
      }, [getOpenInvoiceOnly]);
    });

    await act(async () => {});
    rerender();
    rerender();
    await act(async () => {});

    expect(invoices.getOpenInvoiceOnly).toHaveBeenCalledTimes(1);
  });

  it("todas as funções públicas mantêm a identidade após o loading mudar", async () => {
    billets.getOpenBillets.mockResolvedValue([]);
    const { result } = renderHook(() => useBillet());
    const before = { ...result.current };

    await act(async () => {
      await result.current.getOpenBillets();
    });

    for (const key of Object.keys(before) as Array<keyof typeof before>) {
      if (typeof before[key] === "function") {
        expect(result.current[key]).toBe(before[key]);
      }
    }
  });

  it("getBilletInfo: falha vira null (comportamento preservado) mas registra o erro", async () => {
    billets.fetchBilletInfo.mockRejectedValue(new Error("HTTP 404"));
    const { result } = renderHook(() => useBillet());

    let value: unknown = "pendente";
    await act(async () => {
      value = await result.current.getBilletInfo(1);
    });

    expect(value).toBeNull();
    expect(result.current.error).toBe("HTTP 404");
  });

  it("loading: operação lenta + operação rápida independentes", async () => {
    const slow = deferred<unknown[]>();
    billets.getOpenBillets.mockReturnValueOnce(slow.promise);
    billets.fetchBilletInfo.mockResolvedValue({ id: 1 });
    const { result } = renderHook(() => useBillet());

    let slowDone!: Promise<unknown>;
    act(() => {
      slowDone = result.current.getOpenBillets();
    });
    await act(async () => {
      await result.current.getBilletInfo(1);
    });
    expect(result.current.isLoading).toBe(true); // a lenta continua

    await act(async () => {
      slow.resolve([]);
      await slowDone;
    });
    expect(result.current.isLoading).toBe(false);
  });
});

describe("useCombinedScores: resposta antiga não sobrescreve a nova", () => {
  const getBilletInfo = vi.fn().mockResolvedValue(null);
  const getInvoiceInfo = vi.fn();
  const getClientById = vi.fn().mockResolvedValue({ id: 1 });

  const pageOf = (id: number) => ({
    content: [{ id, status: "PENDING", hasBillet: false, hasInvoice: false }],
    totalPages: 1,
  });

  it("trocar de cliente com a consulta anterior ainda pendente: vale só a mais nova", async () => {
    const slowOld = deferred<ReturnType<typeof pageOf>>();
    scoresSvc.fetchCombinedScores
      .mockReturnValueOnce(slowOld.promise) // cliente 1 (lento)
      .mockResolvedValueOnce(pageOf(22)); // cliente 2 (rápido)
    const { result, rerender } = renderHook(
      ({ clientId }) =>
        useCombinedScores({
          clientId,
          getBilletInfo,
          getInvoiceInfo,
          getClientById,
        }),
      { initialProps: { clientId: 1 } },
    );

    rerender({ clientId: 2 });
    await act(async () => {});
    expect(result.current.scores.map((s) => s.id)).toEqual([22]);

    // A resposta do cliente 1 chega TARDE: não pode substituir a do cliente 2.
    await act(async () => {
      slowOld.resolve(pageOf(11));
      await Promise.resolve();
    });

    expect(result.current.scores.map((s) => s.id)).toEqual([22]);
    expect(result.current.loading).toBe(false);
  });

  it("consulta antiga que FALHA depois não derruba a tela nem mostra erro", async () => {
    const { showError } = await import("@/utils/common/toastUtils");
    const slowOld = deferred<ReturnType<typeof pageOf>>();
    scoresSvc.fetchCombinedScores
      .mockReturnValueOnce(slowOld.promise)
      .mockResolvedValueOnce(pageOf(22));
    const { result, rerender } = renderHook(
      ({ clientId }) =>
        useCombinedScores({
          clientId,
          getBilletInfo,
          getInvoiceInfo,
          getClientById,
        }),
      { initialProps: { clientId: 1 } },
    );
    rerender({ clientId: 2 });
    await act(async () => {});

    await act(async () => {
      slowOld.reject(new Error("HTTP 500"));
      await Promise.resolve();
    });

    expect(showError).not.toHaveBeenCalled();
    expect(result.current.scores.map((s) => s.id)).toEqual([22]);
  });

  it("desmontar invalida a consulta em andamento (sem atualizar estado depois)", async () => {
    const slow = deferred<ReturnType<typeof pageOf>>();
    scoresSvc.fetchCombinedScores.mockReturnValueOnce(slow.promise);
    const { result, unmount } = renderHook(() =>
      useCombinedScores({
        clientId: 1,
        getBilletInfo,
        getInvoiceInfo,
        getClientById,
      }),
    );

    unmount();
    await act(async () => {
      slow.resolve(pageOf(1));
      await Promise.resolve();
    });

    expect(result.current.scores).toEqual([]);
  });

  it("mesma consulta repetida por re-render NÃO é duplicada quando as funções são estáveis", async () => {
    scoresSvc.fetchCombinedScores.mockResolvedValue(pageOf(1));
    const { rerender } = renderHook(() =>
      useCombinedScores({
        clientId: 1,
        getBilletInfo,
        getInvoiceInfo,
        getClientById,
      }),
    );
    await act(async () => {});

    rerender();
    rerender();
    await act(async () => {});

    expect(scoresSvc.fetchCombinedScores).toHaveBeenCalledTimes(1);
  });
});
