/**
 * PEND-01: o que o usuário VÊ depois de um envio em lote. Resultado incerto não é sucesso nem falha,
 * não limpa o rascunho nem fecha o formulário, e nunca convida a reenviar.
 */
import { act, renderHook } from "@testing-library/react";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { jsonResponse, sendCalls, stubSendFetch } from "@/test/http";
import { ApiTransportError } from "@/utils/common/httpError";
import { useBulkNotificationSend } from "./useBulkNotificationSend";

const toast = vi.hoisted(() => ({
  showError: vi.fn(),
  showErrorWithLink: vi.fn(),
  showSuccess: vi.fn(),
  showWarning: vi.fn(),
}));
vi.mock("@/utils/common/toastUtils", () => toast);
const draft = vi.hoisted(() => ({ clearDraft: vi.fn() }));
vi.mock("@/utils/notification/notificationDraft", () => draft);
vi.mock("@/utils/notification/notificationValidation", () => ({
  validarFormulario: () => true,
}));

const ok = () =>
  jsonResponse({
    success: true,
    message: "Enviado com sucesso",
    emailStatus: "OK",
    whatsappStatus: "N/A",
  });
const refused = () =>
  jsonResponse({
    success: false,
    message: "Falha no envio",
    emailStatus: "FALHA",
    whatsappStatus: "N/A",
  });
const lost = () => {
  throw new TypeError("Failed to fetch");
};

const clientes = [
  { id: 1, nome: "Padaria A", selecionado: true },
  { id: 2, nome: "Mercado B", selecionado: true },
  { id: 3, nome: "Sacolão C", selecionado: true },
] as never;

function setup() {
  const onSuccess = vi.fn();
  const hook = renderHook(() =>
    useBulkNotificationSend({
      arquivos: [new File(["x"], "a.pdf")],
      canaisEnvio: { email: true, whatsapp: false },
      clientes,
      tipoDestinatario: "clientes",
      mensagemPersonalizada: "",
      cardValue: 0,
      cashValue: 0,
      destinatariosContabilidade: {
        para: [],
        cc: [],
        cco: [],
        individual: false,
      },
      onSuccess,
    }),
  );
  return { ...hook, onSuccess };
}

/** Responde por cliente, na ordem de `handlers` indexada pelo clientId. */
function respond(handlers: Record<number, () => Response>) {
  return stubSendFetch(async (_u, init) => {
    const id = Number(((init as RequestInit).body as FormData).get("clientId"));
    return handlers[id]();
  });
}

async function send(result: {
  current: { handleEnviar: () => Promise<void> };
}) {
  await act(async () => {
    await result.current.handleEnviar();
  });
}

beforeEach(() => {
  vi.spyOn(console, "error").mockImplementation(() => {});
  vi.stubGlobal("location", { href: "http://localhost/x", pathname: "/x" });
});

describe("envio em lote — o que o usuário vê", () => {
  it("tudo enviado: sucesso, rascunho limpo, formulário concluído, sem avisos", async () => {
    respond({ 1: ok, 2: ok, 3: ok });
    const { result, onSuccess } = setup();

    await send(result);

    expect(toast.showSuccess).toHaveBeenCalledTimes(1);
    expect(draft.clearDraft).toHaveBeenCalledTimes(1);
    expect(onSuccess).toHaveBeenCalledTimes(1);
    expect(toast.showWarning).not.toHaveBeenCalled();
    expect(toast.showError).not.toHaveBeenCalled();
  });

  it("falha confirmada em todos (200 + success:false): erro com os NOMES, sem limpar o formulário", async () => {
    respond({ 1: refused, 2: refused, 3: refused });
    const { result, onSuccess } = setup();

    await send(result);

    expect(toast.showError).toHaveBeenCalledWith(
      expect.stringContaining("Padaria A"),
    );
    expect(toast.showSuccess).not.toHaveBeenCalled();
    expect(onSuccess).not.toHaveBeenCalled();
    expect(toast.showWarning).not.toHaveBeenCalled();
  });

  it("lote misto (sucesso, falha, incerto): três avisos distintos e o formulário NÃO é limpo", async () => {
    respond({ 1: ok, 2: refused, 3: lost });
    const { result, onSuccess } = setup();

    await send(result);

    expect(toast.showSuccess).toHaveBeenCalledWith(
      expect.stringContaining("1 notificação(ões) enviada(s)"),
    );
    expect(toast.showError).toHaveBeenCalledWith(
      "Falha confirmada ao enviar para: Mercado B",
    );
    const warning = toast.showWarning.mock.calls[0][0] as string;
    expect(warning).toContain("Sacolão C");
    expect(warning).toMatch(/pode ter sido entregue/i);
    // Incerto: manter o formulário para o usuário verificar, em vez de apagar o rastro.
    expect(onSuccess).not.toHaveBeenCalled();
    expect(draft.clearDraft).not.toHaveBeenCalled();
  });

  it("só incerto: UM aviso, nenhum erro, nenhum sucesso falso, e nada sugere reenviar", async () => {
    respond({ 1: lost, 2: lost, 3: lost });
    const { result, onSuccess } = setup();

    await send(result);

    expect(toast.showWarning).toHaveBeenCalledTimes(1);
    const warning = toast.showWarning.mock.calls[0][0] as string;
    expect(warning).toMatch(/verifique/i);
    expect(warning).not.toMatch(/tente novamente agora|reenvie/i);
    expect(toast.showError).not.toHaveBeenCalled();
    expect(toast.showSuccess).not.toHaveBeenCalled();
    expect(onSuccess).not.toHaveBeenCalled();
  });

  it("não há reenvio automático: um clique = uma requisição por cliente", async () => {
    const fetchMock = respond({ 1: lost, 2: ok, 3: lost });
    const { result } = setup();

    await send(result);

    expect(sendCalls(fetchMock)).toHaveLength(3);
  });

  it("entrega parcial (e-mail saiu, WhatsApp não): avisa para NÃO reenviar por esse canal", async () => {
    respond({
      1: () =>
        jsonResponse({
          success: false,
          message: "Falha no envio",
          emailStatus: "OK",
          whatsappStatus: "FALHA",
        }),
      2: ok,
      3: ok,
    });
    const { result } = setup();

    await send(result);

    expect(toast.showWarning).toHaveBeenCalledWith(
      expect.stringMatching(/Padaria A: já entregue por EMAIL.*não reenvie/i),
    );
  });

  it("falha de autorização: link de reautorização, como antes", async () => {
    respond({
      1: () =>
        jsonResponse({ message: "Autorize em https://auth.example/x" }, 400),
      2: ok,
      3: ok,
    });
    const { result } = setup();

    await send(result);

    expect(toast.showErrorWithLink).toHaveBeenCalledWith(
      expect.any(String),
      "https://auth.example/x",
    );
  });

  it("`enviando` volta a false ao final, inclusive com resultado incerto", async () => {
    respond({ 1: lost, 2: lost, 3: lost });
    const { result } = setup();

    await send(result);

    expect((result.current as { enviando: boolean }).enviando).toBe(false);
  });
});

describe("envio à contabilidade (uma requisição)", () => {
  function accounting() {
    const onSuccess = vi.fn();
    const hook = renderHook(() =>
      useBulkNotificationSend({
        arquivos: [new File(["x"], "a.pdf")],
        canaisEnvio: { email: true, whatsapp: false },
        clientes: [] as never,
        tipoDestinatario: "contabilidade",
        mensagemPersonalizada: "",
        cardValue: 0,
        cashValue: 0,
        destinatariosContabilidade: {
          para: ["c@x.com"],
          cc: [],
          cco: [],
          individual: false,
        },
        onSuccess,
      }),
    );
    return { ...hook, onSuccess };
  }

  it("resposta perdida: aviso de resultado incerto, formulário preservado", async () => {
    stubSendFetch(async () => {
      throw new ApiTransportError("timeout", "POST");
    });
    const { result, onSuccess } = accounting();

    await send(result);

    expect(toast.showWarning).toHaveBeenCalledWith(
      expect.stringMatching(/Contabilidade/),
    );
    expect(toast.showError).not.toHaveBeenCalled();
    expect(onSuccess).not.toHaveBeenCalled();
  });

  it("sucesso confirmado conclui o formulário", async () => {
    stubSendFetch(async () => ok());
    const { result, onSuccess } = accounting();

    await send(result);

    expect(toast.showSuccess).toHaveBeenCalledTimes(1);
    expect(onSuccess).toHaveBeenCalledTimes(1);
  });
});
