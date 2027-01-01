/**
 * PEND-01 (Etapa 4.1): envio a clientes distingue sucesso confirmado, falha confirmada e resultado
 * incerto. O backend responde 200 com `{ success, message, emailStatus, whatsappStatus }` por cliente
 * e NÃO oferece idempotência nem consulta de status: o frontend nunca reenvia sozinho.
 */
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import {
  isOperationsCall,
  jsonResponse,
  sendCalls,
  stubFetch,
} from "@/test/http";
import { bulkNotificationService } from "./bulkNotificationService";

const ok = (over: object = {}) =>
  jsonResponse({
    success: true,
    message: "Enviado com sucesso",
    emailStatus: "OK",
    whatsappStatus: "N/A",
    ...over,
  });
const refused = (over: object = {}) =>
  jsonResponse({
    success: false,
    message: "Falha no envio",
    emailStatus: "FALHA",
    whatsappStatus: "N/A",
    ...over,
  });

const request = (clientIds: number[], channels = ["email"]) =>
  ({
    files: [new File(["x"], "a.pdf")],
    clientIds,
    channels,
    destinationType: "clientes",
  }) as never;

function clientOf(init: unknown): number {
  return Number(((init as RequestInit).body as FormData).get("clientId"));
}

/** Responde por cliente; a função pode devolver Response, lançar ou nunca resolver. */
function perClient(
  table: Record<number, (init: RequestInit) => Promise<Response> | Response>,
) {
  return stubFetch(async (url, init) => {
    // Consulta de status: o servidor está inalcançável, logo o resultado não é verificável.
    if (isOperationsCall(url))
      return jsonResponse({ message: "indisponível" }, 500);
    const id = clientOf(init);
    const handler = table[id];
    if (!handler) throw new Error(`cliente inesperado ${id}`);
    return handler(init as RequestInit);
  });
}

/** Resposta que não chega, mas obedece ao sinal (como o fetch real). */
const hang = (init: RequestInit) =>
  new Promise<Response>((_res, rej) => {
    init.signal?.addEventListener("abort", () => rej(init.signal?.reason));
  });

beforeEach(() => {
  vi.spyOn(console, "error").mockImplementation(() => {});
  vi.stubGlobal("location", { href: "http://localhost/x", pathname: "/x" });
});
afterEach(() => {
  vi.useRealTimers();
});

describe("sendToClients — categorias de resultado", () => {
  it("todos enviados: confirmados pelo corpo `success: true`", async () => {
    const fetchMock = perClient({ 1: () => ok(), 2: () => ok() });

    const r = await bulkNotificationService.sendBulkNotifications(
      request([1, 2]),
    );

    expect(r).toMatchObject({
      success: true,
      totalSent: 2,
      totalFailed: 0,
      totalUncertain: 0,
      failedRecipients: [],
      uncertainRecipients: [],
    });
    expect(r.results.map((x) => x.outcome)).toEqual(["sent", "sent"]);
    expect(fetchMock).toHaveBeenCalledTimes(2);
  });

  it("REGRESSÃO: HTTP 200 com `success: false` é falha CONFIRMADA (antes contava como enviado)", async () => {
    perClient({ 1: () => refused() });

    const r = await bulkNotificationService.sendBulkNotifications(request([1]));

    expect(r.totalSent).toBe(0);
    expect(r.totalFailed).toBe(1);
    expect(r.success).toBe(false);
    expect(r.results[0]).toMatchObject({
      outcome: "failed",
      message: "Falha no envio",
    });
  });

  it("falha confirmada por erro de aplicação (400): falha, com a mensagem do backend", async () => {
    perClient({
      1: () =>
        jsonResponse(
          { message: 'Cliente "X" não possui e-mail cadastrado.' },
          400,
        ),
    });

    const r = await bulkNotificationService.sendBulkNotifications(request([1]));

    expect(r.results[0]).toMatchObject({
      outcome: "failed",
      message: 'Cliente "X" não possui e-mail cadastrado.',
    });
    expect(r.totalUncertain).toBe(0);
  });

  it("falha PARCIAL (canal BOTH): e-mail entregue + WhatsApp com falha preserva o canal entregue", async () => {
    perClient({
      1: () => refused({ emailStatus: "OK", whatsappStatus: "FALHA" }),
    });

    const r = await bulkNotificationService.sendBulkNotifications(
      request([1], ["email", "whatsapp"]),
    );

    expect(r.results[0].outcome).toBe("failed");
    expect(r.results[0].deliveredChannels).toEqual(["EMAIL"]);
  });

  it.each([
    502, 503, 504, 408,
  ])("HTTP %i (gateway/timeout de infraestrutura): resultado INCERTO, não falha", async (status) => {
    perClient({ 1: () => new Response("<html>gateway</html>", { status }) });

    const r = await bulkNotificationService.sendBulkNotifications(request([1]));

    expect(r.totalUncertain).toBe(1);
    expect(r.totalFailed).toBe(0);
    expect(r.results[0].outcome).toBe("uncertain");
  });

  it("200 sem `success` no corpo: não dá para afirmar envio nem falha -> incerto", async () => {
    perClient({ 1: () => jsonResponse({ message: "ok?" }) });

    const r = await bulkNotificationService.sendBulkNotifications(request([1]));

    expect(r.results[0].outcome).toBe("uncertain");
    expect(r.totalSent).toBe(0);
  });

  it("200 com corpo ilegível (resposta perdida): incerto", async () => {
    perClient({ 1: () => new Response("<<não é json>>", { status: 200 }) });

    const r = await bulkNotificationService.sendBulkNotifications(request([1]));

    expect(r.results[0].outcome).toBe("uncertain");
  });
});

describe("sendToClients — timeout, rede e perda de resposta", () => {
  it("timeout nos cabeçalhos (sem resposta nenhuma): incerto, NÃO falha", async () => {
    vi.useFakeTimers();
    const fetchMock = perClient({ 1: hang });

    const promise = bulkNotificationService.sendBulkNotifications(request([1]));
    await vi.advanceTimersByTimeAsync(130_000);
    const r = await promise;

    expect(r.totalUncertain).toBe(1);
    expect(r.totalFailed).toBe(0);
    expect(r.failedRecipients).toEqual([]);
    expect(r.uncertainRecipients).toEqual(["Cliente ID: 1"]);
    expect(sendCalls(fetchMock)).toHaveLength(1); // nunca reenviado
  });

  it("timeout DEPOIS dos cabeçalhos (corpo travado): incerto", async () => {
    vi.useFakeTimers();
    perClient({
      1: () =>
        new Response(
          new ReadableStream({ start() {} }), // 200 chegou, corpo nunca termina
          { status: 200 },
        ),
    });

    const promise = bulkNotificationService.sendBulkNotifications(request([1]));
    await vi.advanceTimersByTimeAsync(130_000);
    const r = await promise;

    expect(r.results[0].outcome).toBe("uncertain");
    expect(r.totalFailed).toBe(0);
  });

  it("conexão interrompida (rede): incerto", async () => {
    perClient({
      1: () => {
        throw new TypeError("Failed to fetch");
      },
    });

    const r = await bulkNotificationService.sendBulkNotifications(request([1]));

    expect(r.results[0].outcome).toBe("uncertain");
    expect(r.totalUncertain).toBe(1);
    expect(r.totalFailed).toBe(0);
  });

  it("resultado incerto NUNCA é convertido em falha confirmada (nem na mensagem)", async () => {
    perClient({
      1: () => {
        throw new TypeError("Failed to fetch");
      },
    });

    const r = await bulkNotificationService.sendBulkNotifications(request([1]));

    expect(r.message).toMatch(/não foi possível confirmar/i);
    expect(r.message).toMatch(/verifique antes de tentar novamente/i);
    expect(r.message).not.toMatch(/falhou|falha ao enviar/i);
  });
});

describe("sendToClients — lote misto e ausência de reenvio", () => {
  it("sucesso + falha confirmada + incerto: cada um no seu lugar, com contagens separadas", async () => {
    const fetchMock = perClient({
      1: () => ok(),
      2: () => refused(),
      3: () => {
        throw new TypeError("Failed to fetch");
      },
      4: () => ok(),
    });

    const r = await bulkNotificationService.sendBulkNotifications(
      request([1, 2, 3, 4]),
    );

    expect(r.results.map((x) => [x.clientId, x.outcome])).toEqual([
      [1, "sent"],
      [2, "failed"],
      [3, "uncertain"],
      [4, "sent"],
    ]);
    expect(r).toMatchObject({
      totalSent: 2,
      totalFailed: 1,
      totalUncertain: 1,
      failedRecipients: ["Cliente ID: 2"],
      uncertainRecipients: ["Cliente ID: 3"],
    });
    expect(r.message).toContain("2 notificação(ões) enviada(s)");
    expect(r.message).toContain("1 falhou(aram)");
    expect(r.message).toContain("1 sem confirmação");
    // O lote continua depois do incerto, e ninguém é reenviado: 4 destinatários, 4 chamadas.
    expect(sendCalls(fetchMock)).toHaveLength(4);
    const ids = sendCalls(fetchMock).map(([, init]) => clientOf(init));
    expect(ids).toEqual([1, 2, 3, 4]);
  });

  it("nenhum reenvio automático mesmo se todos ficarem incertos (nem com o tempo passando)", async () => {
    vi.useFakeTimers();
    const fetchMock = perClient({
      1: () => {
        throw new TypeError("Failed to fetch");
      },
      2: hang,
    });

    const promise = bulkNotificationService.sendBulkNotifications(
      request([1, 2]),
    );
    await vi.advanceTimersByTimeAsync(10 * 60_000);
    const r = await promise;

    expect(r.totalUncertain).toBe(2);
    expect(sendCalls(fetchMock)).toHaveLength(2);
  });

  it("falha de autorização interrompe o lote e devolve o link (regra de domínio preservada)", async () => {
    const fetchMock = perClient({
      1: () => ok(),
      2: () =>
        jsonResponse(
          { message: "Autorize em https://auth.example/x?y=1" },
          400,
        ),
      3: () => ok(),
    });

    const r = await bulkNotificationService.sendBulkNotifications(
      request([1, 2, 3]),
    );

    expect(r.authorizationUrl).toBe("https://auth.example/x?y=1");
    expect(r.success).toBe(false);
    expect(fetchMock).toHaveBeenCalledTimes(2); // o 3º nem é tentado
  });
});

describe("sendToClients — cancelamento", () => {
  it("cancelado ANTES de começar: nada é enviado e todos ficam 'não tentados'", async () => {
    const fetchMock = perClient({ 1: () => ok(), 2: () => ok() });
    const controller = new AbortController();
    controller.abort();

    const r = await bulkNotificationService.sendBulkNotifications(
      request([1, 2]),
      { signal: controller.signal },
    );

    expect(fetchMock).not.toHaveBeenCalled();
    expect(r.results.map((x) => x.outcome)).toEqual([
      "notAttempted",
      "notAttempted",
    ]);
    expect(r.totalSent + r.totalFailed + r.totalUncertain).toBe(0);
    expect(r.notAttemptedRecipients).toEqual([
      "Cliente ID: 1",
      "Cliente ID: 2",
    ]);
    expect(r.cancelled).toBe(true);
  });

  it("cancelado DEPOIS de a requisição sair: esse destinatário fica INCERTO (o servidor pode ter enviado); os seguintes, não tentados", async () => {
    const controller = new AbortController();
    const fetchMock = perClient({
      1: ok,
      2: hang,
      3: ok,
    });

    const promise = bulkNotificationService.sendBulkNotifications(
      request([1, 2, 3]),
      { signal: controller.signal },
    );
    await vi.waitFor(() => expect(fetchMock).toHaveBeenCalledTimes(2));
    controller.abort();
    const r = await promise;

    expect(r.results.map((x) => [x.clientId, x.outcome])).toEqual([
      [1, "sent"],
      [2, "uncertain"],
      [3, "notAttempted"],
    ]);
    // Cancelar no navegador não é cancelar no servidor: não vira "falha" nem "não enviado".
    expect(r.totalFailed).toBe(0);
    expect(r.cancelled).toBe(true);
    expect(fetchMock).toHaveBeenCalledTimes(2);
  });
});

describe("sendToAccounting — mesma classificação", () => {
  const acc = { files: [new File(["x"], "a.pdf")] } as never;

  it("cancelado ANTES de sair: nada é enviado e o resultado é 'não tentado' (não incerto)", async () => {
    const fetchMock = stubFetch(async () => ok());
    const controller = new AbortController();
    controller.abort();

    const r = await bulkNotificationService.sendToAccounting(
      acc,
      {},
      {
        signal: controller.signal,
      },
    );

    expect(fetchMock).not.toHaveBeenCalled();
    expect(r.results[0].outcome).toBe("notAttempted");
    expect(r.totalUncertain).toBe(0);
  });

  it("sucesso confirmado mantém a mensagem do backend", async () => {
    stubFetch(async () => ok({ message: "Enviado para a contabilidade" }));

    const r = await bulkNotificationService.sendToAccounting(acc, {});

    expect(r).toMatchObject({
      success: true,
      totalSent: 1,
      message: "Enviado para a contabilidade",
    });
  });

  it("200 com `success: false`: falha confirmada, com 'Contabilidade' na lista", async () => {
    stubFetch(async () => refused());

    const r = await bulkNotificationService.sendToAccounting(acc, {});

    expect(r).toMatchObject({
      success: false,
      totalFailed: 1,
      failedRecipients: ["Contabilidade"],
    });
  });

  it("504: incerto (devolvido, não lançado)", async () => {
    stubFetch(async () => new Response("", { status: 504 }));

    const r = await bulkNotificationService.sendToAccounting(acc, {});

    expect(r.totalUncertain).toBe(1);
    expect(r.uncertainRecipients).toEqual(["Contabilidade"]);
  });

  it("recusa de aplicação (413) continua lançando ApiError com a mensagem do backend", async () => {
    stubFetch(async () => jsonResponse({ message: "Anexo muito grande" }, 413));

    await expect(
      bulkNotificationService.sendToAccounting(acc, {}),
    ).rejects.toMatchObject({
      message: "Anexo muito grande",
      status: 413,
    });
  });
});

describe("sendToClients — 500 do proxy x 500 da aplicação", () => {
  it("500 em texto puro (proxy perdeu a conexão com o backend): INCERTO, não falha", async () => {
    perClient({
      1: () =>
        new Response("Internal Server Error", {
          status: 500,
          headers: { "Content-Type": "text/plain" },
        }),
    });

    const r = await bulkNotificationService.sendBulkNotifications(request([1]));

    expect(r.results[0].outcome).toBe("uncertain");
    expect(r.totalFailed).toBe(0);
  });

  it("500 com JSON do backend: falha CONFIRMADA, com a mensagem dele", async () => {
    perClient({
      1: () => jsonResponse({ message: "Erro interno ao enviar" }, 500),
    });

    const r = await bulkNotificationService.sendBulkNotifications(request([1]));

    expect(r.results[0]).toMatchObject({
      outcome: "failed",
      message: "Erro interno ao enviar",
    });
  });
});
