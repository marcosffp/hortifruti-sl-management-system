/**
 * Backend SIMULADO dos testes de navegador (Playwright). Não é o backend real: ele só reproduz o
 * contrato HTTP que o frontend consome (auth, clientes, notificações, extratos e /operations) e
 * deixa o teste escolher, por cenário, como cada envio/importação termina — inclusive derrubando
 * a conexão no meio, que é o que o navegador enxerga num timeout/queda de rede.
 *
 * Controle (usado só pelos testes): POST /__reset {scenario}, POST /__resolve, GET /__calls.
 * Nunca fala com banco, e-mail, WhatsApp, Sicoob ou BB.
 */
import http from "node:http";

const PORT = Number(process.env.MOCK_BACKEND_PORT ?? 4010);

const USER = {
  id: 1,
  username: "gestor",
  name: "Gestor E2E",
  roles: ["MANAGER"],
  environment: "prod",
  mustChangePassword: false,
};

const CLIENTS = [
  ["Padaria Alfa", "alfa@example.com"],
  ["Mercado Beta", "beta@example.com"],
  ["Sacolão Gama", "gama@example.com"],
].map(([clientName, email], i) => ({
  id: i + 1,
  clientName,
  nickname: null,
  variablePrice: false,
  document: `0000000000${i}`,
  phoneNumber: `3199999000${i}`,
  address: "Rua E2E, 1",
  email,
  stateRegistration: null,
  stateIndicator: null,
  cideCode: null,
  onlyBillet: false,
  requiresPurchaseProof: false,
  lastPurchaseDate: null,
}));

const DEFAULT_SCENARIO = {
  /** Atraso (ms) de cada envio de notificação / importação — dá tempo de clicar em "Cancelar". */
  delayMs: 0,
  /** clientId -> "ok" | "drop" | "refuse". `drop`: o servidor não confirma (conexão cai) e o item fica UNKNOWN. */
  notification: {},
  /** "ok" | "drop-finished" (resposta perdida, mas o servidor TERMINOU) | "drop-unknown" (perdida e sem desfecho). */
  sicoob: "ok",
  bb: "ok",
  /** Atributo SameSite dos cookies de sessão emitidos por POST /auth ("None" como em prod/hml, ou "Lax"). */
  cookieSameSite: "None",
  /** Rotas /maps/*: "ok" | "429" (cota do usuário esgotada) | "502" (fornecedor fora do ar). */
  maps: "ok",
};

let scenario = structuredClone(DEFAULT_SCENARIO);
/** operationId -> { type, items: Map<recipient, item>, cancelRequested } */
let operations = new Map();
let calls = [];

const now = () => new Date().toISOString();

function newItem(recipient) {
  return {
    recipient,
    status: "PENDING",
    message: null,
    detail: null,
    finishedAt: null,
  };
}

function counts(items) {
  const c = {
    pending: 0,
    processing: 0,
    succeeded: 0,
    failed: 0,
    unknown: 0,
    cancelled: 0,
  };
  for (const it of items) c[it.status.toLowerCase()] += 1;
  return c;
}

function stateOf(items) {
  const s = new Set(items.map((i) => i.status));
  if (s.has("PROCESSING")) return "PROCESSING";
  if (s.has("PENDING") && s.size === 1) return "PENDING";
  if (s.size === 1) return [...s][0];
  if (s.has("UNKNOWN")) return "UNKNOWN";
  return "PARTIAL";
}

function snapshot(id) {
  const op = operations.get(id);
  const items = [...op.items.values()];
  return {
    operationId: id,
    type: op.type,
    state: stateOf(items),
    cancelRequested: op.cancelRequested,
    counts: counts(items),
    items,
    createdAt: op.createdAt,
    updatedAt: now(),
  };
}

function ensureOperation(id, type, recipients = []) {
  if (!operations.has(id)) {
    operations.set(id, {
      type,
      items: new Map(recipients.map((r) => [r, newItem(r)])),
      cancelRequested: false,
      createdAt: now(),
    });
  }
  return operations.get(id);
}

function itemFor(op, recipient) {
  if (!op.items.has(recipient)) op.items.set(recipient, newItem(recipient));
  return op.items.get(recipient);
}

const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

function readBody(req) {
  return new Promise((resolve) => {
    const chunks = [];
    req.on("data", (c) => chunks.push(c));
    req.on("end", () => resolve(Buffer.concat(chunks)));
  });
}

function send(res, status, body) {
  res.writeHead(status, { "Content-Type": "application/json" });
  res.end(body === undefined ? "" : JSON.stringify(body));
}

/** Derruba a conexão sem responder: para o navegador, é uma resposta perdida. */
function dropConnection(res) {
  res.socket?.destroy();
}

function finish(item, status, message, detail = null) {
  item.status = status;
  item.message = message;
  item.detail = detail;
  item.finishedAt = now();
}

async function handleNotification(req, res, _url) {
  const raw = (await readBody(req)).toString("latin1");
  const clientId = Number(/name="clientId"\r\n\r\n(\d+)/.exec(raw)?.[1]);
  const key = String(req.headers["idempotency-key"] ?? "");
  calls.push({ kind: "notification", clientId, key });

  const op = ensureOperation(key, "NOTIFICATION_CLIENT");
  const item = itemFor(op, `client:${clientId}`);
  const reply = (extra) => ({
    success: false,
    message: "",
    emailStatus: "N/A",
    whatsappStatus: "N/A",
    ...extra,
  });

  if (item.status === "CANCELLED") {
    return send(
      res,
      200,
      reply({ message: "Operação cancelada", operationState: "CANCELLED" }),
    );
  }
  if (["SUCCEEDED", "FAILED", "UNKNOWN"].includes(item.status)) {
    // Mesma chave, item já decidido: nunca envia de novo (idempotência).
    const ok = item.status === "SUCCEEDED";
    return send(
      res,
      200,
      reply({
        success: ok,
        message: item.message ?? "",
        emailStatus: ok ? "OK" : "FALHA",
        operationState: item.status,
      }),
    );
  }

  item.status = "PROCESSING";
  await sleep(scenario.delayMs);

  const mode = scenario.notification[clientId] ?? "ok";
  if (mode === "drop") {
    // O servidor não chegou a confirmar o envio: o estado oficial fica UNKNOWN.
    finish(item, "UNKNOWN", "Resultado do envio não confirmado");
    calls.push({ kind: "notification-dropped", clientId, key });
    return dropConnection(res);
  }
  if (mode === "refuse") {
    finish(item, "FAILED", "Falha no envio", { emailStatus: "FALHA" });
    return send(
      res,
      200,
      reply({
        message: "Falha no envio",
        emailStatus: "FALHA",
        operationState: "FAILED",
      }),
    );
  }
  finish(item, "SUCCEEDED", "Enviado com sucesso", { emailStatus: "OK" });
  return send(
    res,
    200,
    reply({
      success: true,
      message: "Enviado com sucesso",
      emailStatus: "OK",
      operationState: "SUCCEEDED",
    }),
  );
}

async function handleImport(req, res, _url, bank) {
  const key = String(req.headers["idempotency-key"] ?? "");
  calls.push({ kind: `import-${bank}`, key });
  const op = ensureOperation(key, "STATEMENT_IMPORT");
  const item =
    [...op.items.values()].find((i) => i.recipient.startsWith(`${bank}:`)) ??
    itemFor(op, `${bank}:?`);

  const summary =
    bank === "sicoob"
      ? {
          alreadyProcessed: false,
          periodStart: "2026-12-01",
          periodEnd: "2026-12-17",
          totalSaved: 3,
          totalDuplicatedSkipped: 1,
        }
      : {
          alreadyProcessed: false,
          periodStart: "2026-12-01",
          periodEnd: "2026-12-17",
          totalSaved: 2,
          totalDuplicatedSkipped: 0,
        };

  if (item.status === "CANCELLED") {
    return send(res, 409, {
      code: "OPERATION_CANCELLED",
      message: "Operação cancelada",
    });
  }
  if (item.status === "SUCCEEDED") return send(res, 200, item.detail);

  item.status = "PROCESSING";
  await sleep(scenario.delayMs);

  const mode = scenario[bank];
  if (mode === "drop-finished") {
    // O banco foi consultado e os lançamentos gravados; só a resposta se perdeu.
    finish(item, "SUCCEEDED", "Importação concluída", summary);
    return dropConnection(res);
  }
  if (mode === "drop-unknown") {
    finish(item, "UNKNOWN", "Resultado da importação não confirmado");
    return dropConnection(res);
  }
  finish(item, "SUCCEEDED", "Importação concluída", summary);
  return send(res, 200, summary);
}

async function route(req, res) {
  const url = new URL(req.url ?? "/", `http://${req.headers.host}`);
  const path = url.pathname;
  const method = req.method ?? "GET";

  // ---- controle dos testes
  if (path === "/__reset" && method === "POST") {
    const body = JSON.parse((await readBody(req)).toString() || "{}");
    scenario = {
      ...structuredClone(DEFAULT_SCENARIO),
      ...(body.scenario ?? {}),
    };
    operations = new Map();
    calls = [];
    return send(res, 200, { ok: true });
  }
  if (path === "/__resolve" && method === "POST") {
    // O servidor "descobre" o desfecho dos itens UNKNOWN (ex.: conferência com o provedor).
    for (const op of operations.values()) {
      for (const item of op.items.values()) {
        if (item.status === "UNKNOWN") {
          const detail =
            op.type === "STATEMENT_IMPORT"
              ? {
                  alreadyProcessed: false,
                  periodStart: "2026-12-01",
                  periodEnd: "2026-12-17",
                  totalSaved: 3,
                  totalDuplicatedSkipped: 1,
                }
              : { emailStatus: "OK" };
          finish(item, "SUCCEEDED", "Confirmado", detail);
        }
      }
    }
    return send(res, 200, { ok: true });
  }
  if (path === "/__calls") return send(res, 200, calls);

  // ---- cookies de sessão (testes de SameSite, P-04): mesmos atributos do AuthController real
  if (path === "/auth" && method === "POST") {
    const attrs = `HttpOnly; Secure; SameSite=${scenario.cookieSameSite}`;
    res.setHeader("Set-Cookie", [
      `auth_token=jwt-fake; ${attrs}; Path=/; Max-Age=900`,
      `refresh_token=refresh-fake; ${attrs}; Path=/api/auth; Max-Age=604800`,
    ]);
    return send(res, 200, USER);
  }
  if (path === "/auth/logout" && method === "POST") {
    const attrs = `HttpOnly; Secure; SameSite=${scenario.cookieSameSite}`;
    res.setHeader("Set-Cookie", [
      `auth_token=; ${attrs}; Path=/; Max-Age=0`,
      `refresh_token=; ${attrs}; Path=/api/auth; Max-Age=0`,
    ]);
    return send(res, 200, {});
  }
  // Diz se o cookie de sessão CHEGOU ao backend e de que Origin veio a requisição.
  if (path === "/__whoami" || path === "/auth/__whoami") {
    // Cabeçalhos padrão do Spring Security, para medir se o Next os duplica ao repassar /api.
    res.setHeader("X-Content-Type-Options", "nosniff");
    res.setHeader("X-Frame-Options", "DENY");
    return send(res, 200, {
      method,
      cookieSent: /(?:^|;\s*)auth_token=jwt-fake/.test(
        req.headers.cookie ?? "",
      ),
      refreshCookieSent: /(?:^|;\s*)refresh_token=refresh-fake/.test(
        req.headers.cookie ?? "",
      ),
      origin: req.headers.origin ?? null,
    });
  }
  // Página "de outro site": um formulário que dispara um POST cross-site contra o front.
  if (path === "/__attacker") {
    const target = url.searchParams.get("target") ?? "";
    const verb = url.searchParams.get("method") === "GET" ? "GET" : "POST";
    res.writeHead(200, { "Content-Type": "text/html" });
    return res.end(
      `<form id="f" method="${verb}" action="${target}"><input name="x" value="1"></form><script>document.getElementById("f").submit()</script>`,
    );
  }

  // ---- mapas (backend real: MapsController). Sem Google, sem OSRM, sem coordenadas reais.
  if (path.startsWith("/maps/")) {
    calls.push({
      kind: `maps:${path}`,
      key: url.searchParams.get("input") ?? "",
    });
    if (scenario.maps === "429") {
      return send(res, 429, {
        error: "Muitas Requisições",
        message:
          "Muitas consultas de mapa em pouco tempo. Aguarde alguns segundos e tente novamente.",
      });
    }
    if (scenario.maps === "502") {
      return send(res, 502, {
        error: "Serviço de mapas indisponível",
        message: "Não foi possível consultar endereços agora.",
      });
    }
    if (path === "/maps/places/autocomplete") {
      return send(res, 200, [
        {
          description: `${url.searchParams.get("input")} - Cidade Fictícia`,
          place_id: "ChIJ_fake-1",
        },
      ]);
    }
    if (path === "/maps/places/details") {
      return send(res, 200, {
        address: "Rua Fictícia, 10",
        place_id: url.searchParams.get("placeId"),
        coordenadas: { lat: 0.1, lng: 0.1 },
      });
    }
    if (path === "/maps/route")
      return send(res, 200, [
        { lat: 0.1, lng: 0.1 },
        { lat: 0.2, lng: 0.2 },
      ]);
  }

  // ---- contrato do frontend
  if (path === "/auth/me") return send(res, 200, USER);
  if (path === "/auth/refresh") return send(res, 200, USER);
  if (path === "/clients" && method === "GET") return send(res, 200, CLIENTS);

  if (path === "/api/notifications/client/documents" && method === "POST") {
    return handleNotification(req, res, url);
  }
  if (path === "/statements/sicoob-api/import" && method === "POST") {
    return handleImport(req, res, url, "sicoob");
  }
  if (path === "/statements/bb-api/import" && method === "POST") {
    return handleImport(req, res, url, "bb");
  }

  if (path === "/api/operations" && method === "POST") {
    const body = JSON.parse((await readBody(req)).toString() || "{}");
    ensureOperation(body.operationId, body.type, body.recipients);
    calls.push({ kind: "register", key: body.operationId });
    return send(res, 200, snapshot(body.operationId));
  }
  const opMatch = /^\/api\/operations\/([^/]+)(\/cancel)?$/.exec(path);
  if (opMatch) {
    const [, id, cancel] = opMatch;
    if (!operations.has(id))
      return send(res, 404, { message: "Operação não encontrada" });
    if (cancel && method === "POST") {
      const op = operations.get(id);
      op.cancelRequested = true;
      for (const item of op.items.values()) {
        if (item.status === "PENDING")
          finish(item, "CANCELLED", "Cancelado antes de ser processado");
      }
      calls.push({ kind: "cancel", key: id });
      return send(res, 200, snapshot(id));
    }
    calls.push({ kind: "status", key: id });
    return send(res, 200, snapshot(id));
  }

  // ---- telas que carregam dados de fundo: respostas vazias e válidas
  if (
    path === "/transactions/revenue" ||
    path === "/transactions/expenses" ||
    path === "/transactions/balance"
  ) {
    return send(res, 200, 0);
  }
  if (path === "/transactions/categories") return send(res, 200, []);
  if (path === "/transactions") {
    return send(res, 200, {
      content: [],
      totalElements: 0,
      totalPages: 0,
      number: 0,
      size: 20,
    });
  }
  if (method === "GET") return send(res, 200, []);
  return send(res, 404, { message: `rota não simulada: ${method} ${path}` });
}

http
  .createServer((req, res) => {
    route(req, res).catch((error) => {
      console.error("[mock-backend]", error);
      if (!res.headersSent) send(res, 500, { message: String(error) });
    });
  })
  .listen(PORT, "127.0.0.1", () => {
    console.log(`[mock-backend] http://127.0.0.1:${PORT}`);
  });
