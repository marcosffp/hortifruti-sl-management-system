import { renderHook, waitFor } from "@testing-library/react";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { ApiError } from "@/utils/common/httpError";
import { useAccountingRecipients } from "./useAccountingRecipients";

const getAccountingRecipients = vi.fn();
vi.mock("@/services/notification/bulkNotificationService", () => ({
  bulkNotificationService: {
    getAccountingRecipients: (...args: unknown[]) =>
      getAccountingRecipients(...args),
  },
}));

const showError = vi.fn();
vi.mock("@/utils/common/toastUtils", () => ({
  showError: (...args: unknown[]) => showError(...args),
  showSuccess: vi.fn(),
}));

beforeEach(() => {
  getAccountingRecipients.mockReset();
  showError.mockReset();
  vi.spyOn(console, "error").mockImplementation(() => {});
});

describe("useAccountingRecipients — comportamento da tela", () => {
  it("desabilitado: não consulta", () => {
    renderHook(() => useAccountingRecipients(false, vi.fn()));
    expect(getAccountingRecipients).not.toHaveBeenCalled();
  });

  it("sucesso com e-mails: preenche e não avisa erro", async () => {
    getAccountingRecipients.mockResolvedValue(["a@contab.com"]);
    const onLoaded = vi.fn();

    renderHook(() => useAccountingRecipients(true, onLoaded));

    await waitFor(() =>
      expect(onLoaded).toHaveBeenCalledWith(["a@contab.com"]),
    );
    expect(showError).not.toHaveBeenCalled();
  });

  it("sucesso com lista vazia: preenche vazio e NÃO mostra erro (é ausência de cadastro)", async () => {
    getAccountingRecipients.mockResolvedValue([]);
    const onLoaded = vi.fn();

    renderHook(() => useAccountingRecipients(true, onLoaded));

    await waitFor(() => expect(onLoaded).toHaveBeenCalledWith([]));
    expect(showError).not.toHaveBeenCalled();
  });

  it.each([
    [
      "401",
      new ApiError("Autenticação necessária. Faça login para continuar.", 401),
    ],
    [
      "403",
      new ApiError("Você não tem permissão para acessar este recurso.", 403),
    ],
    ["500", new ApiError("Erro inesperado.", 500)],
    ["rede", new TypeError("Failed to fetch")],
  ])("falha %s: avisa o usuário e NÃO preenche como se não houvesse destinatários", async (_nome, erro) => {
    getAccountingRecipients.mockRejectedValue(erro);
    const onLoaded = vi.fn();

    renderHook(() => useAccountingRecipients(true, onLoaded));

    await waitFor(() => expect(showError).toHaveBeenCalledTimes(1));
    expect(showError.mock.calls[0][0]).toMatch(
      /não foi possível carregar os destinatários da contabilidade/i,
    );
    expect(onLoaded).not.toHaveBeenCalled();
  });

  it("a mensagem de erro de rede é a de conexão, não 'Failed to fetch'", async () => {
    getAccountingRecipients.mockRejectedValue(new TypeError("Failed to fetch"));
    renderHook(() => useAccountingRecipients(true, vi.fn()));

    await waitFor(() => expect(showError).toHaveBeenCalled());
    expect(showError.mock.calls[0][0]).toMatch(/conectar ao servidor/i);
  });

  it("depois de uma falha, tenta de novo quando a aba é reaberta", async () => {
    getAccountingRecipients.mockRejectedValueOnce(new ApiError("Erro", 503));
    getAccountingRecipients.mockResolvedValueOnce(["a@contab.com"]);
    const onLoaded = vi.fn();
    const { rerender } = renderHook(
      ({ on }) => useAccountingRecipients(on, onLoaded),
      {
        initialProps: { on: true },
      },
    );
    await waitFor(() => expect(showError).toHaveBeenCalledTimes(1));

    rerender({ on: false });
    rerender({ on: true });

    await waitFor(() =>
      expect(onLoaded).toHaveBeenCalledWith(["a@contab.com"]),
    );
    expect(getAccountingRecipients).toHaveBeenCalledTimes(2);
  });

  it("depois de um sucesso, não consulta de novo ao reabrir a aba", async () => {
    getAccountingRecipients.mockResolvedValue(["a@contab.com"]);
    const onLoaded = vi.fn();
    const { rerender } = renderHook(
      ({ on }) => useAccountingRecipients(on, onLoaded),
      {
        initialProps: { on: true },
      },
    );
    await waitFor(() => expect(onLoaded).toHaveBeenCalledTimes(1));

    rerender({ on: false });
    rerender({ on: true });

    expect(getAccountingRecipients).toHaveBeenCalledTimes(1);
  });

  it("desmontar antes da resposta não preenche nem avisa", async () => {
    let resolve!: (v: string[]) => void;
    getAccountingRecipients.mockReturnValue(
      new Promise<string[]>((r) => {
        resolve = r;
      }),
    );
    const onLoaded = vi.fn();
    const { unmount } = renderHook(() =>
      useAccountingRecipients(true, onLoaded),
    );

    unmount();
    resolve(["a@contab.com"]);
    await Promise.resolve();

    expect(onLoaded).not.toHaveBeenCalled();
    expect(showError).not.toHaveBeenCalled();
  });
});
