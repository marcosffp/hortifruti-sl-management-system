import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { jsonResponse } from "@/test/http";
import {
  ApiTransportError,
  isAbortError,
  isNetworkError,
  isOutcomeUncertain,
  isTimeoutError,
} from "@/utils/common/httpError";
import { HTTP_TIMEOUT_MS, transportFetch } from "./transport";

/** `fetch` que nunca responde por conta própria, mas respeita o `signal` como o real. */
function hangingFetch() {
  return vi.fn((_input: unknown, init?: RequestInit) => {
    return new Promise<Response>((_resolve, reject) => {
      init?.signal?.addEventListener("abort", () =>
        reject(init.signal?.reason),
      );
    });
  });
}

beforeEach(() => {
  vi.useFakeTimers();
});

afterEach(() => {
  vi.useRealTimers();
});

describe("transportFetch — resposta normal", () => {
  it("devolve a Response e não deixa timer pendente", async () => {
    vi.stubGlobal(
      "fetch",
      vi.fn(async () => jsonResponse({ ok: true })),
    );

    const response = await transportFetch("/api/x");

    expect(response.status).toBe(200);
    expect(vi.getTimerCount()).toBe(0);
  });

  it("repassa método, corpo e demais opções ao fetch nativo", async () => {
    const fetchMock = vi.fn(async () => jsonResponse({}));
    vi.stubGlobal("fetch", fetchMock);

    await transportFetch("/api/x", { method: "PUT", body: "{}" });

    const [url, init] = fetchMock.mock.calls[0] as unknown as [
      string,
      RequestInit,
    ];
    expect(url).toBe("/api/x");
    expect(init.method).toBe("PUT");
    expect(init.body).toBe("{}");
    expect(init.signal).toBeInstanceOf(AbortSignal);
  });
});

describe("transportFetch — timeout por tipo de operação", () => {
  it.each([
    ["GET", undefined, HTTP_TIMEOUT_MS.read],
    ["POST", "{}", HTTP_TIMEOUT_MS.write],
    ["PUT", "{}", HTTP_TIMEOUT_MS.write],
    ["PATCH", "{}", HTTP_TIMEOUT_MS.write],
    ["DELETE", undefined, HTTP_TIMEOUT_MS.write],
  ])("%s usa o prazo padrão da operação", async (method, body, expected) => {
    vi.stubGlobal("fetch", hangingFetch());

    const promise = transportFetch("/api/x", { method, body });
    const assertion = expect(promise).rejects.toMatchObject({
      name: "TimeoutError",
    });

    await vi.advanceTimersByTimeAsync(expected - 1);
    // ainda dentro do prazo: não pode ter expirado antes da hora
    expect(vi.getTimerCount()).toBe(1);
    await vi.advanceTimersByTimeAsync(1);
    await assertion;
  });

  it("upload (FormData) usa o prazo de transferência, maior que o de escrita comum", async () => {
    vi.stubGlobal("fetch", hangingFetch());
    const form = new FormData();
    form.append("file", new Blob(["x"]), "x.pdf");

    const promise = transportFetch("/api/upload", {
      method: "POST",
      body: form,
    });
    const assertion = expect(promise).rejects.toMatchObject({
      name: "TimeoutError",
    });

    await vi.advanceTimersByTimeAsync(HTTP_TIMEOUT_MS.write + 1);
    expect(vi.getTimerCount()).toBe(1); // ainda esperando: 60 s não bastam para upload
    await vi.advanceTimersByTimeAsync(
      HTTP_TIMEOUT_MS.transfer - HTTP_TIMEOUT_MS.write,
    );
    await assertion;
  });

  it("timeoutMs explícito prevalece sobre o padrão", async () => {
    vi.stubGlobal("fetch", hangingFetch());

    const promise = transportFetch("/api/x", { timeoutMs: 1_000 });
    const assertion = expect(promise).rejects.toMatchObject({
      name: "TimeoutError",
    });
    await vi.advanceTimersByTimeAsync(1_000);
    await assertion;
  });

  it("timeoutMs 0 desliga o prazo", async () => {
    vi.stubGlobal("fetch", hangingFetch());

    void transportFetch("/api/x", { timeoutMs: 0 }).catch(() => {});
    await vi.advanceTimersByTimeAsync(10 * 60_000);

    expect(vi.getTimerCount()).toBe(0);
  });

  it("timeout é ApiTransportError(kind=timeout), distinto de rede e de cancelamento", async () => {
    vi.stubGlobal("fetch", hangingFetch());

    const promise = transportFetch("/api/x", { timeoutMs: 500 });
    const caught = promise.catch((e) => e);
    await vi.advanceTimersByTimeAsync(500);
    const error = await caught;

    expect(error).toBeInstanceOf(ApiTransportError);
    expect(error.kind).toBe("timeout");
    expect(isTimeoutError(error)).toBe(true);
    expect(isNetworkError(error)).toBe(false);
    expect(isAbortError(error)).toBe(false);
  });

  it("timeout em ESCRITA é resultado incerto; em leitura não é", async () => {
    vi.stubGlobal("fetch", hangingFetch());

    const write = transportFetch("/api/x", {
      method: "POST",
      timeoutMs: 100,
    }).catch((e) => e);
    const read = transportFetch("/api/y", { timeoutMs: 100 }).catch((e) => e);
    await vi.advanceTimersByTimeAsync(100);

    expect(isOutcomeUncertain(await write)).toBe(true);
    expect(isOutcomeUncertain(await read)).toBe(false);
  });
});

describe("transportFetch — cancelamento", () => {
  it("cancelamento do chamador propaga o AbortError nativo (não é timeout nem rede)", async () => {
    vi.stubGlobal("fetch", hangingFetch());
    const controller = new AbortController();

    const caught = transportFetch("/api/x", {
      signal: controller.signal,
    }).catch((e) => e);
    controller.abort();
    const error = await caught;

    expect(isAbortError(error)).toBe(true);
    expect(error).not.toBeInstanceOf(ApiTransportError);
    expect(isNetworkError(error)).toBe(false);
    expect(isTimeoutError(error)).toBe(false);
    expect(vi.getTimerCount()).toBe(0);
  });

  it("sinal já abortado: nem chega a chamar o fetch", async () => {
    const fetchMock = hangingFetch();
    vi.stubGlobal("fetch", fetchMock);
    const controller = new AbortController();
    controller.abort();

    const error = await transportFetch("/api/x", {
      signal: controller.signal,
    }).catch((e) => e);

    expect(isAbortError(error)).toBe(true);
    expect(fetchMock).not.toHaveBeenCalled();
  });

  it("cancelamento por substituição (motivo customizado) também não vira falha de comunicação", async () => {
    vi.stubGlobal("fetch", hangingFetch());
    const controller = new AbortController();

    const caught = transportFetch("/api/x", {
      signal: controller.signal,
    }).catch((e) => e);
    controller.abort(new DOMException("Consulta substituída", "AbortError"));
    const error = await caught;

    expect(isAbortError(error)).toBe(true);
    expect(isNetworkError(error)).toBe(false);
  });

  it("cancelar o chamador NÃO é confundido com timeout mesmo com prazo pendente", async () => {
    vi.stubGlobal("fetch", hangingFetch());
    const controller = new AbortController();

    const caught = transportFetch("/api/x", {
      signal: controller.signal,
      timeoutMs: 5_000,
    }).catch((e) => e);
    await vi.advanceTimersByTimeAsync(1_000);
    controller.abort();
    const error = await caught;

    expect(isAbortError(error)).toBe(true);
    expect(isTimeoutError(error)).toBe(false);
  });
});

describe("transportFetch — falhas de rede", () => {
  it("TypeError do fetch vira ApiTransportError(kind=network) preservando a mensagem", async () => {
    vi.stubGlobal(
      "fetch",
      vi.fn(async () => {
        throw new TypeError("Failed to fetch");
      }),
    );

    const error = await transportFetch("/api/x").catch((e) => e);

    expect(error).toBeInstanceOf(ApiTransportError);
    expect(error.kind).toBe("network");
    expect(error.message).toBe("Failed to fetch");
    expect(isNetworkError(error)).toBe(true);
    expect(isTimeoutError(error)).toBe(false);
  });

  it("falha de rede em escrita é incerta; em leitura não", async () => {
    vi.stubGlobal(
      "fetch",
      vi.fn(async () => {
        throw new TypeError("Failed to fetch");
      }),
    );

    expect(
      isOutcomeUncertain(
        await transportFetch("/api/x", { method: "DELETE" }).catch((e) => e),
      ),
    ).toBe(true);
    expect(
      isOutcomeUncertain(await transportFetch("/api/x").catch((e) => e)),
    ).toBe(false);
  });

  it("exceção que não é de rede nem cancelamento segue intacta", async () => {
    const boom = new RangeError("bug");
    vi.stubGlobal(
      "fetch",
      vi.fn(async () => {
        throw boom;
      }),
    );

    await expect(transportFetch("/api/x")).rejects.toBe(boom);
  });

  it("nunca repete sozinho: um fetch, uma tentativa", async () => {
    const fetchMock = vi.fn(async () => {
      throw new TypeError("Failed to fetch");
    });
    vi.stubGlobal("fetch", fetchMock);

    await transportFetch("/api/x").catch(() => {});
    await vi.advanceTimersByTimeAsync(60_000);

    expect(fetchMock).toHaveBeenCalledTimes(1);
  });
});

// ---------------------------------------------------------------------------------------------
// Etapa 4.1 (PEND-03): o timeout continua valendo DEPOIS dos cabeçalhos, durante o corpo.
// ---------------------------------------------------------------------------------------------

const encoder = new TextEncoder();

/**
 * Resposta cujos cabeçalhos chegam já, mas cujo corpo é alimentado à mão pelo teste. Não observa o
 * `AbortSignal` (como um corpo "mudo"), para provar que o transporte aborta por conta própria.
 */
function manualBody(status = 200, headers: HeadersInit = {}) {
  let ctl!: ReadableStreamDefaultController<Uint8Array>;
  const cancel = vi.fn();
  const pulled = vi.fn();
  const body = new ReadableStream<Uint8Array>(
    {
      start(c) {
        ctl = c;
      },
      pull() {
        pulled();
      },
      cancel,
    },
    { highWaterMark: 0 },
  );
  return {
    response: new Response(body, { status, headers }),
    push: (text: string) => ctl.enqueue(encoder.encode(text)),
    end: () => ctl.close(),
    fail: (error: unknown) => ctl.error(error),
    cancel,
    pulled,
  };
}

describe("transportFetch — timeout durante o corpo", () => {
  it("cabeçalhos imediatos + corpo que TRAVA: o timeout dispara na leitura do corpo", async () => {
    const src = manualBody();
    vi.stubGlobal(
      "fetch",
      vi.fn(async () => src.response),
    );

    const response = await transportFetch("/api/x", { timeoutMs: 1_000 });
    // Os cabeçalhos chegaram; antes desta etapa o timer já estava desligado aqui.
    const reading = response.text().catch((e) => e);
    await vi.advanceTimersByTimeAsync(999);
    expect(vi.getTimerCount()).toBe(1); // ainda esperando o corpo
    await vi.advanceTimersByTimeAsync(1);
    const error = await reading;

    expect(error).toBeInstanceOf(ApiTransportError);
    expect(error.kind).toBe("timeout");
    expect(isTimeoutError(error)).toBe(true);
    expect(isNetworkError(error)).toBe(false);
    expect(src.cancel).toHaveBeenCalled(); // a fonte é liberada
    expect(vi.getTimerCount()).toBe(0);
  });

  it("corpo que termina dentro do prazo: conteúdo íntegro e nenhum timer sobrando", async () => {
    const src = manualBody();
    vi.stubGlobal(
      "fetch",
      vi.fn(async () => src.response),
    );

    const response = await transportFetch("/api/x", { timeoutMs: 1_000 });
    const reading = response.text();
    await vi.advanceTimersByTimeAsync(500);
    src.push("olá ");
    await vi.advanceTimersByTimeAsync(300);
    src.push("mundo");
    src.end();

    expect(await reading).toBe("olá mundo");
    expect(vi.getTimerCount()).toBe(0);
  });

  it("prazo é de INATIVIDADE: download longo que progride não expira", async () => {
    const src = manualBody();
    vi.stubGlobal(
      "fetch",
      vi.fn(async () => src.response),
    );

    const response = await transportFetch("/api/x", { timeoutMs: 1_000 });
    const reading = response.text();
    for (let i = 0; i < 5; i++) {
      await vi.advanceTimersByTimeAsync(800); // < 1 s entre pedaços; 4 s no total
      src.push(`p${i}`);
    }
    src.end();

    expect(await reading).toBe("p0p1p2p3p4");
  });

  it("corpo que para NO MEIO (depois de alguns bytes) também expira", async () => {
    const src = manualBody();
    vi.stubGlobal(
      "fetch",
      vi.fn(async () => src.response),
    );

    const response = await transportFetch("/api/x", { timeoutMs: 1_000 });
    const reading = response.text().catch((e) => e);
    await vi.advanceTimersByTimeAsync(100);
    src.push("metade");
    await vi.advanceTimersByTimeAsync(1_000);

    expect(isTimeoutError(await reading)).toBe(true);
  });

  it("timeout no corpo de uma ESCRITA é resultado incerto", async () => {
    const src = manualBody();
    vi.stubGlobal(
      "fetch",
      vi.fn(async () => src.response),
    );

    const response = await transportFetch("/api/x", {
      method: "POST",
      timeoutMs: 500,
    });
    const reading = response.json().catch((e) => e);
    await vi.advanceTimersByTimeAsync(500);

    expect(isOutcomeUncertain(await reading)).toBe(true);
  });

  it.each([
    ["JSON", (r: Response) => r.json(), '{"a":1}', { a: 1 }],
    ["texto", (r: Response) => r.text(), "oi", "oi"],
  ])("resposta %s lenta mas dentro do prazo", async (_n, read, raw, expected) => {
    const src = manualBody();
    vi.stubGlobal(
      "fetch",
      vi.fn(async () => src.response),
    );

    const response = await transportFetch("/api/x", { timeoutMs: 1_000 });
    const reading = read(response);
    await vi.advanceTimersByTimeAsync(900);
    src.push(raw);
    src.end();

    expect(await reading).toEqual(expected);
  });

  it("resposta Blob (arquivo): bytes e tipo preservados", async () => {
    const src = manualBody(200, { "Content-Type": "application/pdf" });
    vi.stubGlobal(
      "fetch",
      vi.fn(async () => src.response),
    );

    const response = await transportFetch("/api/x", { timeoutMs: 1_000 });
    const reading = response.blob();
    src.push("%PDF-1.4");
    src.end();
    const blob = await reading;

    expect(blob.size).toBe(8);
    expect(blob.type).toBe("application/pdf");
  });

  it("Blob que trava expira, em vez de pendurar o download", async () => {
    const src = manualBody(200, { "Content-Type": "application/pdf" });
    vi.stubGlobal(
      "fetch",
      vi.fn(async () => src.response),
    );

    const response = await transportFetch("/api/x", { timeoutMs: 1_000 });
    const reading = response.blob().catch((e) => e);
    await vi.advanceTimersByTimeAsync(1_000);

    expect(isTimeoutError(await reading)).toBe(true);
  });

  it("timeoutMs 0 desliga também o prazo do corpo", async () => {
    const src = manualBody();
    vi.stubGlobal(
      "fetch",
      vi.fn(async () => src.response),
    );

    const response = await transportFetch("/api/x", { timeoutMs: 0 });
    void response.text().catch(() => {});
    await vi.advanceTimersByTimeAsync(10 * 60_000);

    expect(vi.getTimerCount()).toBe(0);
  });
});

describe("transportFetch — cancelamento e erro durante o corpo", () => {
  it("cancelamento do chamador durante a leitura: AbortError, fonte liberada, sem timer", async () => {
    const src = manualBody();
    vi.stubGlobal(
      "fetch",
      vi.fn(async () => src.response),
    );
    const controller = new AbortController();

    const response = await transportFetch("/api/x", {
      signal: controller.signal,
      timeoutMs: 5_000,
    });
    const reading = response.text().catch((e) => e);
    await vi.advanceTimersByTimeAsync(100);
    controller.abort();
    const error = await reading;

    expect(isAbortError(error)).toBe(true);
    expect(isTimeoutError(error)).toBe(false);
    expect(isNetworkError(error)).toBe(false);
    expect(src.cancel).toHaveBeenCalled();
    expect(vi.getTimerCount()).toBe(0);
  });

  it("erro de rede no meio do corpo vira ApiTransportError(network)", async () => {
    const src = manualBody();
    vi.stubGlobal(
      "fetch",
      vi.fn(async () => src.response),
    );

    const response = await transportFetch("/api/x", { timeoutMs: 1_000 });
    const reading = response.text().catch((e) => e);
    src.push("parcial");
    await vi.advanceTimersByTimeAsync(10);
    src.fail(new TypeError("network error"));
    const error = await reading;

    expect(error).toBeInstanceOf(ApiTransportError);
    expect(error.kind).toBe("network");
    expect(vi.getTimerCount()).toBe(0);
  });

  it("consumidor que desiste do corpo (cancel) libera timer e fonte", async () => {
    const src = manualBody();
    vi.stubGlobal(
      "fetch",
      vi.fn(async () => src.response),
    );

    const response = await transportFetch("/api/x", { timeoutMs: 1_000 });
    await response.body?.cancel();

    expect(src.cancel).toHaveBeenCalled();
    expect(vi.getTimerCount()).toBe(0);
  });

  it("consumidor que desiste do corpo também libera o vínculo com o sinal externo", async () => {
    const src = manualBody();
    vi.stubGlobal(
      "fetch",
      vi.fn(async () => src.response),
    );
    const controller = new AbortController();
    const add = vi.spyOn(controller.signal, "addEventListener");
    const remove = vi.spyOn(controller.signal, "removeEventListener");

    const response = await transportFetch("/api/x", {
      signal: controller.signal,
    });
    await response.body?.cancel();

    const count = (spy: typeof add) =>
      spy.mock.calls.filter(([type]) => type === "abort").length;
    expect(count(add)).toBe(1);
    expect(count(remove)).toBe(1);
  });
});

describe("transportFetch — corpo sem vazamento e sem buffering", () => {
  it("o corpo só é lido quando o consumidor pede (sem pré-leitura nem buffering)", async () => {
    const src = manualBody();
    vi.stubGlobal(
      "fetch",
      vi.fn(async () => src.response),
    );

    const response = await transportFetch("/api/x", { timeoutMs: 1_000 });
    await vi.advanceTimersByTimeAsync(5_000);

    expect(src.pulled).not.toHaveBeenCalled();
    expect(response.bodyUsed).toBe(false);
    expect(vi.getTimerCount()).toBe(0); // sem leitura pendente, sem timer
  });

  it("o corpo é consumido UMA vez; clone() continua disponível para ler o erro", async () => {
    const src = manualBody(500);
    vi.stubGlobal(
      "fetch",
      vi.fn(async () => src.response),
    );

    const response = await transportFetch("/api/x", { timeoutMs: 1_000 });
    const copy = response.clone();
    const original = response.text();
    const cloned = copy.text();
    src.push('{"message":"falhou"}');
    src.end();

    expect(await cloned).toBe('{"message":"falhou"}');
    expect(await original).toBe('{"message":"falhou"}');
    expect(response.bodyUsed).toBe(true);
  });

  it("status, statusText e cabeçalhos da resposta original são mantidos", async () => {
    const src = manualBody(422, { "X-Request-Id": "rq-7" });
    vi.stubGlobal(
      "fetch",
      vi.fn(async () => src.response),
    );

    const response = await transportFetch("/api/x");

    expect(response.status).toBe(422);
    expect(response.ok).toBe(false);
    expect(response.headers.get("X-Request-Id")).toBe("rq-7");
  });

  it("resposta sem corpo (204): devolvida como veio e sem timer", async () => {
    vi.stubGlobal(
      "fetch",
      vi.fn(async () => new Response(null, { status: 204 })),
    );

    const response = await transportFetch("/api/x");

    expect(response.status).toBe(204);
    expect(vi.getTimerCount()).toBe(0);
  });

  it("listeners do sinal externo: o vínculo é removido ao fim do corpo (sem vazamento)", async () => {
    const src = manualBody();
    vi.stubGlobal(
      "fetch",
      vi.fn(async () => src.response),
    );
    const controller = new AbortController();
    const add = vi.spyOn(controller.signal, "addEventListener");
    const remove = vi.spyOn(controller.signal, "removeEventListener");

    const response = await transportFetch("/api/x", {
      signal: controller.signal,
    });
    const reading = response.text();
    src.push("x");
    src.end();
    await reading;

    const added = add.mock.calls.filter(([type]) => type === "abort").length;
    const removed = remove.mock.calls.filter(
      ([type]) => type === "abort",
    ).length;
    expect(added).toBe(1);
    expect(removed).toBe(1);
  });

  it("listeners do sinal externo: também removidos em erro nos cabeçalhos", async () => {
    vi.stubGlobal(
      "fetch",
      vi.fn(async () => {
        throw new TypeError("Failed to fetch");
      }),
    );
    const controller = new AbortController();
    const add = vi.spyOn(controller.signal, "addEventListener");
    const remove = vi.spyOn(controller.signal, "removeEventListener");

    await transportFetch("/api/x", { signal: controller.signal }).catch(
      () => {},
    );

    expect(add.mock.calls.length).toBe(remove.mock.calls.length);
  });

  it("o sinal externo continua funcionando depois dos cabeçalhos (preservado)", async () => {
    const src = manualBody();
    vi.stubGlobal(
      "fetch",
      vi.fn(async () => src.response),
    );
    const controller = new AbortController();

    const response = await transportFetch("/api/x", {
      signal: controller.signal,
    });
    expect(controller.signal.aborted).toBe(false);
    const reading = response.text().catch((e) => e);
    controller.abort();

    expect(isAbortError(await reading)).toBe(true);
  });
});
