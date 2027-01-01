import { act, renderHook } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";
import { isAbortError } from "@/utils/common/httpError";
import { useLatestQuery } from "./useLatestQuery";

function deferred<T>() {
  let resolve!: (v: T) => void;
  let reject!: (e: unknown) => void;
  const promise = new Promise<T>((res, rej) => {
    resolve = res;
    reject = rej;
  });
  return { promise, resolve, reject };
}

describe("useLatestQuery", () => {
  it("consulta inicial: devolve o dado e o loading volta a false", async () => {
    const { result } = renderHook(() => useLatestQuery());

    let value!: string;
    await act(async () => {
      value = await result.current.query("k", async () => "ok");
    });

    expect(value).toBe("ok");
    expect(result.current.isFetching).toBe(false);
  });

  it("mesma chave: a nova cancela a anterior (sinal abortado) e a antiga nunca entrega dado", async () => {
    const a = deferred<string>();
    const b = deferred<string>();
    const signals: AbortSignal[] = [];
    const { result } = renderHook(() => useLatestQuery());

    let pa!: Promise<unknown>;
    let pb!: Promise<unknown>;
    act(() => {
      const track = (promise: Promise<string>) => (signal: AbortSignal) => {
        signals.push(signal);
        return promise;
      };
      pa = result.current.query("k", track(a.promise)).catch((e) => e);
      pb = result.current.query("k", track(b.promise));
    });
    expect(signals[0].aborted).toBe(true);
    expect(signals[1].aborted).toBe(false);

    await act(async () => {
      b.resolve("novo");
      a.resolve("velho"); // chega depois, mesmo sem o serviço respeitar o sinal
      await Promise.all([pa, pb]);
    });

    expect(await pb).toBe("novo");
    expect(isAbortError(await pa)).toBe(true);
  });

  it("resposta fora de ordem em 5 trocas rápidas: só a última entrega", async () => {
    const gates = Array.from({ length: 5 }, () => deferred<number>());
    const { result } = renderHook(() => useLatestQuery());

    const outcomes: Array<Promise<unknown>> = [];
    act(() => {
      gates.forEach((g, i) => {
        outcomes.push(
          result.current
            .query("k", () => g.promise)
            .catch((e) => (isAbortError(e) ? "abortada" : e)),
        );
        void i;
      });
    });
    await act(async () => {
      for (let i = 4; i >= 0; i--) gates[i].resolve(i);
      await Promise.all(outcomes);
    });

    expect(await Promise.all(outcomes)).toEqual([
      "abortada",
      "abortada",
      "abortada",
      "abortada",
      4,
    ]);
  });

  it("chaves diferentes não se cancelam", async () => {
    const { result } = renderHook(() => useLatestQuery());

    let out!: string[];
    await act(async () => {
      out = await Promise.all([
        result.current.query("a", async () => "A"),
        result.current.query("b", async () => "B"),
      ]);
    });

    expect(out).toEqual(["A", "B"]);
  });

  it("loading por contador: terminar uma consulta não apaga o loading da outra", async () => {
    const a = deferred<string>();
    const b = deferred<string>();
    const { result } = renderHook(() => useLatestQuery());

    let pa!: Promise<unknown>;
    let pb!: Promise<unknown>;
    act(() => {
      pa = result.current.query("a", () => a.promise);
      pb = result.current.query("b", () => b.promise);
    });
    expect(result.current.isFetching).toBe(true);
    await act(async () => {
      a.resolve("x");
      await pa;
    });
    expect(result.current.isFetching).toBe(true);
    await act(async () => {
      b.resolve("y");
      await pb;
    });
    expect(result.current.isFetching).toBe(false);
  });

  it("consulta substituída libera o loading na hora, sem depender do serviço", async () => {
    const never = new Promise<string>(() => {});
    const { result } = renderHook(() => useLatestQuery());

    let first!: Promise<unknown>;
    await act(async () => {
      first = result.current.query("k", () => never).catch(() => {});
      await result.current.query("k", async () => "rápida");
      await first;
    });

    expect(result.current.isFetching).toBe(false);
  });

  it("erro seguido de sucesso: onError só para a falha real e o loading estabiliza", async () => {
    const onError = vi.fn();
    const { result } = renderHook(() => useLatestQuery());

    await act(async () => {
      await result.current
        .query(
          "k",
          async () => {
            throw new Error("HTTP 500");
          },
          { onError },
        )
        .catch(() => {});
    });
    expect(onError).toHaveBeenCalledTimes(1);
    expect(result.current.isFetching).toBe(false);

    await act(async () => {
      await result.current.query("k", async () => "ok", { onError });
    });
    expect(onError).toHaveBeenCalledTimes(1);
  });

  it("onError NÃO é chamado para consulta cancelada nem substituída", async () => {
    const onError = vi.fn();
    const slow = deferred<string>();
    const { result } = renderHook(() => useLatestQuery());

    let old!: Promise<unknown>;
    await act(async () => {
      old = result.current
        .query("k", () => slow.promise, { onError })
        .catch(() => {});
      await result.current.query("k", async () => "nova");
      slow.reject(new Error("HTTP 500 da antiga"));
      await old;
    });

    expect(onError).not.toHaveBeenCalled();
  });

  it("onStart é chamado a cada consulta", async () => {
    const onStart = vi.fn();
    const { result } = renderHook(() => useLatestQuery());

    await act(async () => {
      await result.current.query("k", async () => 1, { onStart });
      await result.current.query("k", async () => 2, { onStart });
    });

    expect(onStart).toHaveBeenCalledTimes(2);
  });

  it("desmontar cancela as consultas em andamento", async () => {
    let signal!: AbortSignal;
    const { result, unmount } = renderHook(() => useLatestQuery());

    act(() => {
      void result.current
        .query("k", (s) => {
          signal = s;
          return new Promise<string>(() => {});
        })
        .catch(() => {});
    });
    expect(signal.aborted).toBe(false);

    unmount();

    expect(signal.aborted).toBe(true);
  });

  it("sinal do chamador: cancelá-lo cancela a consulta e o vínculo é removido ao final", async () => {
    const caller = new AbortController();
    const add = vi.spyOn(caller.signal, "addEventListener");
    const remove = vi.spyOn(caller.signal, "removeEventListener");
    const { result } = renderHook(() => useLatestQuery());

    let p!: Promise<unknown>;
    act(() => {
      p = result.current
        .query("k", () => new Promise<string>(() => {}), {
          signal: caller.signal,
        })
        .catch((e) => e);
    });
    let error: unknown;
    await act(async () => {
      caller.abort();
      error = await p;
    });

    expect(isAbortError(error)).toBe(true);
    expect(add.mock.calls.length).toBe(remove.mock.calls.length);
    expect(result.current.isFetching).toBe(false);
  });

  it("sinal do chamador já abortado: a consulta nasce cancelada", async () => {
    const caller = new AbortController();
    caller.abort();
    const run = vi.fn((_s: AbortSignal) => new Promise<string>(() => {}));
    const { result } = renderHook(() => useLatestQuery());

    const error = await result.current
      .query("k", run, { signal: caller.signal })
      .catch((e) => e);

    expect(isAbortError(error)).toBe(true);
    expect(run.mock.calls[0][0].aborted).toBe(true);
  });

  it("`query` é estável entre renderizações e mudanças de loading", async () => {
    const { result, rerender } = renderHook(() => useLatestQuery());
    const before = result.current.query;

    rerender();
    await act(async () => {
      await result.current.query("k", async () => 1);
    });

    expect(result.current.query).toBe(before);
  });
});
