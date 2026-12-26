/**
 * PEND-01 no modal de documentos do agrupamento: resultado incerto não fecha o modal e não é
 * apresentado como sucesso nem como erro; sucesso confirmado fecha.
 */
import { fireEvent, render, screen, waitFor } from "@testing-library/react";
import { beforeEach, describe, expect, it, vi } from "vitest";
import type { ScoreWithBilletInfo } from "@/components/modules/purchase/combined-scores/types";
import { jsonResponse, sendCalls, stubSendFetch } from "@/test/http";
import SendGroupingDocumentsModal from "./SendGroupingDocumentsModal";

const toast = vi.hoisted(() => ({
  showError: vi.fn(),
  showErrorWithLink: vi.fn(),
  showSuccess: vi.fn(),
  showWarning: vi.fn(),
}));
vi.mock("@/utils/common/toastUtils", () => toast);

const score = {
  id: 1,
  clientId: 7,
  hasBillet: false,
  hasInvoice: false,
  yourNumber: "100",
} as unknown as ScoreWithBilletInfo;
const client = {
  id: 7,
  clientName: "Padaria A",
  email: "padaria@example.com",
} as never;

async function openAndSend() {
  const onClose = vi.fn();
  const { container } = render(
    <SendGroupingDocumentsModal
      open
      onClose={onClose}
      score={score}
      client={client}
    />,
  );
  const input = container.querySelector(
    'input[type="file"]',
  ) as HTMLInputElement;
  fireEvent.change(input, {
    target: {
      files: [new File(["conteudo"], "nota.pdf", { type: "application/pdf" })],
    },
  });
  fireEvent.click(
    await screen.findByRole("button", { name: /enviar e-mail/i }),
  );
  return onClose;
}

beforeEach(() => {
  vi.spyOn(console, "error").mockImplementation(() => {});
  vi.stubGlobal("location", { href: "http://localhost/x", pathname: "/x" });
});

describe("SendGroupingDocumentsModal — resultado do envio", () => {
  it("sucesso confirmado: avisa e FECHA o modal", async () => {
    stubSendFetch(async () =>
      jsonResponse({ success: true, message: "Enviado com sucesso" }),
    );

    const onClose = await openAndSend();

    await waitFor(() => expect(onClose).toHaveBeenCalledTimes(1));
    expect(toast.showSuccess).toHaveBeenCalledWith(
      expect.stringContaining("Padaria A"),
    );
  });

  it("resposta perdida: aviso de resultado INCERTO, modal continua aberto, sem sucesso nem erro", async () => {
    stubSendFetch(async () => {
      throw new TypeError("Failed to fetch");
    });

    const onClose = await openAndSend();

    await waitFor(() => expect(toast.showWarning).toHaveBeenCalledTimes(1));
    expect(toast.showWarning.mock.calls[0][0]).toMatch(/Padaria A/);
    expect(toast.showWarning.mock.calls[0][0]).toMatch(
      /pode ter sido entregue/i,
    );
    expect(onClose).not.toHaveBeenCalled();
    expect(toast.showSuccess).not.toHaveBeenCalled();
    expect(toast.showError).not.toHaveBeenCalled();
  });

  it("falha confirmada (200 + success:false): erro, modal continua aberto", async () => {
    stubSendFetch(async () =>
      jsonResponse({
        success: false,
        message: "Falha no envio",
        emailStatus: "FALHA",
        whatsappStatus: "N/A",
      }),
    );

    const onClose = await openAndSend();

    await waitFor(() =>
      expect(toast.showError).toHaveBeenCalledWith(
        "Falha ao enviar todas as notificações",
      ),
    );
    expect(onClose).not.toHaveBeenCalled();
    expect(toast.showWarning).not.toHaveBeenCalled();
  });

  it("um clique = uma única requisição (sem reenvio), mesmo com resultado incerto", async () => {
    const fetchMock = stubSendFetch(async () => {
      throw new TypeError("Failed to fetch");
    });

    await openAndSend();
    await waitFor(() => expect(toast.showWarning).toHaveBeenCalled());

    expect(sendCalls(fetchMock)).toHaveLength(1);
  });
});
