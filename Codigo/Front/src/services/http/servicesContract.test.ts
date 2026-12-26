/**
 * FRONT-009: contrato dos serviços migrados para o cliente HTTP central. Cada serviço mantém o seu
 * contrato de domínio (rota, verbo, corpo, mensagem ao usuário), mas todo o transporte — erro,
 * timeout, resultado incerto, ausência de retry em escrita — vem do mesmo lugar.
 */
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { callUrl, jsonResponse, sendCalls, stubFetch } from "@/test/http";
import { getErrorMessage } from "@/types/common/errorType";
import {
  ApiError,
  isApiError,
  isNetworkError,
  isOutcomeUncertain,
  isTimeoutError,
} from "@/utils/common/httpError";
import { HTTP_TIMEOUT_MS } from "./transport";

const networkDown = () => {
  throw new TypeError("Failed to fetch");
};

/** `fetch` que não responde, mas obedece ao sinal (como o real). */
function hanging() {
  return stubFetch(
    (_url, init) =>
      new Promise<Response>((_res, rej) => {
        init?.signal?.addEventListener("abort", () => rej(init.signal?.reason));
      }),
  );
}

beforeEach(() => {
  vi.spyOn(console, "error").mockImplementation(() => {});
  vi.stubGlobal("location", { href: "http://localhost/x", pathname: "/x" });
});

afterEach(() => {
  vi.useRealTimers();
});

async function load() {
  return {
    backup: (await import("@/services/backup/backupService")).backupService,
    billet: (await import("@/services/billet/billetService")).billetService,
    bulk: (await import("@/services/notification/bulkNotificationService"))
      .bulkNotificationService,
    client: (await import("@/services/purchase/clientService")).clientService,
    captura: (await import("@/services/purchase/capturaNotaService"))
      .capturaNotaService,
    tx: (await import("@/services/finance/transactionService"))
      .transactionService,
    report: (await import("@/services/invoice/reportService")).reportService,
    cep: (await import("@/services/maps/cepService")).cepService,
  };
}

describe("backupService", () => {
  it("getStorage: erro em texto puro chega ao usuário (sem perder a mensagem)", async () => {
    const { backup } = await load();
    stubFetch(
      async () => new Response("Sem espaço no volume", { status: 500 }),
    );

    const error = await backup.getStorage().catch((e) => e);

    expect(isApiError(error)).toBe(true);
    expect(error.message).toBe("Sem espaço no volume");
    expect(error.status).toBe(500);
  });

  it("getStorage: HTML/stack trace de proxy não vira mensagem", async () => {
    const { backup } = await load();
    stubFetch(
      async () =>
        new Response("<html><body>502 Bad Gateway</body></html>", {
          status: 502,
        }),
    );

    const error = await backup.getStorage().catch((e) => e);

    expect(error.message).not.toMatch(/<html>|Bad Gateway/);
    expect(error.message).toMatch(/\(HTTP 502\)/);
  });

  it("startBackup: mensagem e requestId do backend preservados", async () => {
    const { backup } = await load();
    stubFetch(async () =>
      jsonResponse({ message: "Intervalo inválido", requestId: "rq-9" }, 400),
    );

    const error = await backup.startBackup("2026-01-01").catch((e) => e);

    expect(error.message).toBe("Intervalo inválido");
    expect(error.requestId).toBe("rq-9");
  });

  it("startBackup: operação longa (120 s) e SEM retry em timeout", async () => {
    vi.useFakeTimers();
    const { backup } = await load();
    const fetchMock = hanging();

    const caught = backup.startBackup().catch((e) => e);
    await vi.advanceTimersByTimeAsync(HTTP_TIMEOUT_MS.write + 1_000);
    expect(vi.getTimerCount()).toBe(1); // 60 s passaram: ainda aguardando
    await vi.advanceTimersByTimeAsync(HTTP_TIMEOUT_MS.transfer);
    const error = await caught;

    expect(isTimeoutError(error)).toBe(true);
    expect(isOutcomeUncertain(error)).toBe(true);
    expect(fetchMock).toHaveBeenCalledTimes(1);
  });
});

describe("billetService", () => {
  it("cancelBilletByNumber: erro em texto puro preservado; sucesso devolve o texto", async () => {
    const { billet } = await load();
    stubFetch(async () => new Response("Boleto já baixado", { status: 409 }));
    const error = await billet.cancelBilletByNumber("123").catch((e) => e);
    expect(error.message).toBe("Boleto já baixado");
    expect(error.status).toBe(409);

    stubFetch(async () => new Response("Cancelado", { status: 200 }));
    expect(await billet.cancelBilletByNumber("123")).toBe("Cancelado");
  });

  it("markBilletAsPaid: erro JSON do backend preservado", async () => {
    const { billet } = await load();
    stubFetch(async () =>
      jsonResponse({ error: "Conflito", message: "Já liquidado" }, 409),
    );

    const error = await billet.markBilletAsPaid(5).catch((e) => e);

    expect(error.message).toBe("Já liquidado");
  });

  it("generateBillet: timeout vira resultado incerto, nunca é repetido e a mensagem NÃO manda tentar de novo", async () => {
    vi.useFakeTimers();
    const { billet } = await load();
    const fetchMock = hanging();

    const caught = billet.generateBillet(42, "SN-1").catch((e) => e);
    await vi.advanceTimersByTimeAsync(HTTP_TIMEOUT_MS.transfer + 1);
    const error = await caught;
    await vi.advanceTimersByTimeAsync(60_000);

    expect(isOutcomeUncertain(error)).toBe(true);
    expect(getErrorMessage(error)).toMatch(/verifique o resultado/i);
    expect(getErrorMessage(error)).not.toMatch(/tente novamente/i);
    expect(fetchMock).toHaveBeenCalledTimes(1);
  });

  it("generateBillet: a mensagem de desfecho incerto do BACKEND é preservada integralmente", async () => {
    const { billet } = await load();
    const longMessage = `${"Resultado incerto na emissão do boleto. ".repeat(6)}NÃO emita novamente.`;
    stubFetch(async () => jsonResponse({ message: longMessage }, 502));

    const error = await billet.generateBillet(42, "SN-1").catch((e) => e);

    expect(error).toBeInstanceOf(ApiError);
    expect(error.message).toContain("NÃO emita novamente.");
  });
});

describe("bulkNotificationService", () => {
  it("erro genérico: ApiError com mensagem do backend", async () => {
    const { bulk } = await load();
    stubFetch(async () => jsonResponse({ message: "Anexo muito grande" }, 413));

    const error = await bulk
      .sendToAccounting({ files: [new File(["x"], "a.pdf")] } as never, {})
      .catch((e) => e);

    expect(error.message).toBe("Anexo muito grande");
    expect(error.status).toBe(413);
  });

  it("falha de autorização com URL: devolve authorizationUrl (regra de domínio preservada)", async () => {
    const { bulk } = await load();
    stubFetch(async () =>
      jsonResponse(
        { message: "Autorize em https://accounts.example/auth?x=1" },
        400,
      ),
    );

    const result = await bulk.sendToAccounting(
      { files: [new File(["x"], "a.pdf")] } as never,
      {},
    );

    expect(result.success).toBe(false);
    expect(result.authorizationUrl).toBe("https://accounts.example/auth?x=1");
  });

  it("envio sem resposta (rede): resultado INCERTO estruturado (não falha), uma única tentativa", async () => {
    const { bulk } = await load();
    const fetchMock = stubFetch((url) =>
      String(url).includes("/operations")
        ? jsonResponse({ message: "indisponível" }, 500)
        : networkDown(),
    );

    const result = await bulk.sendToAccounting(
      { files: [new File(["x"], "a.pdf")] } as never,
      {},
    );

    expect(result.totalUncertain).toBe(1);
    expect(result.totalFailed).toBe(0);
    expect(result.totalSent).toBe(0);
    expect(result.results[0].outcome).toBe("uncertain");
    expect(sendCalls(fetchMock)).toHaveLength(1);
  });
});

describe("clientService (criação e alteração)", () => {
  it("createClient: 400 preserva a mensagem do backend e o requestId", async () => {
    const { client } = await load();
    stubFetch(async () =>
      jsonResponse({ message: "CNPJ já cadastrado", requestId: "rq-1" }, 400),
    );

    const error = await client.createClient({} as never).catch((e) => e);

    expect(error.message).toBe("CNPJ já cadastrado");
    expect(error.requestId).toBe("rq-1");
  });

  it("updateClient: sem mensagem do backend, fallback COM status", async () => {
    const { client } = await load();
    stubFetch(async () => jsonResponse({}, 500));

    const error = await client.updateClient(3, {} as never).catch((e) => e);

    expect(error.message).toBe("Erro ao atualizar cliente (HTTP 500)");
  });

  it("createClient: sem resposta, não repete (evita cliente duplicado) e avisa que o resultado é incerto", async () => {
    const { client } = await load();
    const fetchMock = stubFetch(networkDown);

    const error = await client.createClient({} as never).catch((e) => e);

    expect(fetchMock).toHaveBeenCalledTimes(1);
    expect(isOutcomeUncertain(error)).toBe(true);
  });

  it("getAllClients (leitura): repete em falha de rede e se recupera", async () => {
    vi.useFakeTimers();
    const { client } = await load();
    let calls = 0;
    stubFetch(async () => {
      calls += 1;
      if (calls === 1) throw new TypeError("Failed to fetch");
      return jsonResponse([{ id: 1 }]);
    });

    const promise = client.getAllClients();
    await vi.advanceTimersByTimeAsync(500);

    expect(await promise).toEqual([{ id: 1 }]);
    expect(calls).toBe(2);
  });
});

describe("capturaNotaService.confirmar (lança a compra)", () => {
  const payload = { clienteId: 1, itens: [] } as never;

  it("POST com JSON e cookies; sucesso sem corpo é aceito", async () => {
    const { captura } = await load();
    const fetchMock = stubFetch(
      async () => new Response(null, { status: 204 }),
    );

    await expect(captura.confirmar(9, payload)).resolves.toBeUndefined();

    expect(callUrl(fetchMock, 0)).toBe(
      "/api/api/compras/notas/pendentes/9/confirmar",
    );
    const init = fetchMock.mock.calls[0][1] as RequestInit;
    expect(init.method).toBe("POST");
    expect(init.credentials).toBe("include");
    expect(JSON.parse(init.body as string)).toEqual(payload);
  });

  it("422: mensagem do backend preservada", async () => {
    const { captura } = await load();
    stubFetch(async () => jsonResponse({ message: "Itens sem produto" }, 422));

    const error = await captura.confirmar(9, payload).catch((e) => e);

    expect(error.message).toBe("Itens sem produto");
    expect(error.status).toBe(422);
  });

  it("resposta perdida: resultado incerto e NENHUM reenvio (evita lançar a compra duas vezes)", async () => {
    vi.useFakeTimers();
    const { captura } = await load();
    const fetchMock = hanging();

    const caught = captura.confirmar(9, payload).catch((e) => e);
    await vi.advanceTimersByTimeAsync(HTTP_TIMEOUT_MS.write + 1);
    const error = await caught;
    await vi.advanceTimersByTimeAsync(60_000);

    expect(isOutcomeUncertain(error)).toBe(true);
    expect(fetchMock).toHaveBeenCalledTimes(1);
  });
});

describe("transactionService", () => {
  it("deleteTransaction: 204 sem corpo é sucesso", async () => {
    const { tx } = await load();
    stubFetch(async () => new Response(null, { status: 204 }));

    await expect(tx.deleteTransaction(1)).resolves.toBeUndefined();
  });

  it("updateTransaction: preserva codHistory/batch/sourceAgency no corpo enviado", async () => {
    const { tx } = await load();
    const fetchMock = stubFetch(async () => jsonResponse({ id: 1 }));
    const body = {
      document: "",
      history: "h",
      category: "c",
      transactionType: "DEBITO" as const,
      transactionDate: "2026-12-01",
      amount: 10,
      codHistory: "COD-1",
      batch: "",
      sourceAgency: null,
    };

    await tx.updateTransaction(1, body);

    const init = fetchMock.mock.calls[0][1] as RequestInit;
    expect(JSON.parse(init.body as string)).toEqual(body);
  });

  it("consulta cancelada propaga AbortError (não é erro de rede nem de timeout)", async () => {
    const { tx } = await load();
    hanging();
    const controller = new AbortController();

    const caught = tx
      .getAllTransactions(
        undefined,
        undefined,
        undefined,
        0,
        20,
        controller.signal,
      )
      .catch((e) => e);
    controller.abort();
    const error = await caught;

    expect(error.name).toBe("AbortError");
    expect(isNetworkError(error)).toBe(false);
    expect(isTimeoutError(error)).toBe(false);
  });
});

describe("reportService / downloads", () => {
  it("fetchMonthlyReport: devolve o arquivo", async () => {
    const { report } = await load();
    stubFetch(
      async () =>
        new Response(new Uint8Array([1, 2, 3]), {
          headers: { "Content-Type": "application/pdf" },
        }),
    );

    const blob = await report.fetchMonthlyReport("2026-12-01", "2026-12-31");

    expect(blob.size).toBe(3);
  });

  it("fetchMonthlyReport: erro HTTP com mensagem do backend", async () => {
    const { report } = await load();
    stubFetch(async () =>
      jsonResponse({ message: "Sem dados no período" }, 404),
    );

    const error = await report
      .fetchMonthlyReport("2026-12-01", "2026-12-31")
      .catch((e) => e);

    expect(error.message).toBe("Sem dados no período");
  });
});

describe("cepService (serviço externo)", () => {
  it("não envia cookies ao ViaCEP", async () => {
    const { cep } = await load();
    const fetchMock = stubFetch(async () =>
      jsonResponse({ cep: "30130-010", logradouro: "Rua X" }),
    );

    await cep.consultarCep("30130010");

    expect(callUrl(fetchMock, 0)).toBe(
      "https://viacep.com.br/ws/30130010/json/",
    );
    expect(
      (fetchMock.mock.calls[0][1] as RequestInit).credentials,
    ).toBeUndefined();
  });

  it("falha continua devolvendo null (comportamento anterior)", async () => {
    vi.useFakeTimers();
    const { cep } = await load();
    stubFetch(networkDown);

    const promise = cep.consultarCep("30130010");
    await vi.advanceTimersByTimeAsync(10_000);

    expect(await promise).toBeNull();
  });
});

describe("authService usa o transporte, sem refresh próprio", () => {
  it("login com 401 NÃO dispara refresh e preserva retryAfter", async () => {
    const { authService } = await import("@/services/user/authService");
    const fetchMock = stubFetch(async () =>
      jsonResponse({ message: "Credenciais inválidas", retryAfter: 30 }, 401),
    );

    const error = await authService
      .login({ username: "a", password: "b" })
      .catch((e) => e);

    expect(error.retryAfter).toBe(30);
    expect(error.status).toBe(401);
    expect(fetchMock).toHaveBeenCalledTimes(1);
  });

  it("me(): timeout vira 'unavailable' (nunca 'unauthenticated')", async () => {
    vi.useFakeTimers();
    const { authService } = await import("@/services/user/authService");
    hanging();

    const promise = authService.me();
    await vi.advanceTimersByTimeAsync(HTTP_TIMEOUT_MS.read + 1);

    expect(await promise).toEqual({ status: "unavailable" });
  });

  it("refresh(): rede fora vira 'unavailable' e só uma tentativa", async () => {
    const { authService } = await import("@/services/user/authService");
    const fetchMock = stubFetch(networkDown);

    expect(await authService.refresh()).toEqual({ status: "unavailable" });
    expect(fetchMock).toHaveBeenCalledTimes(1);
  });
});
