/**
 * Lançamentos financeiros (FRONT-007/FRONT-014): datas civis sem deslocamento, falha de consulta
 * distinta de ausência de dados, nenhum "R$ 0,00" fabricado, e a lista é recarregada depois de
 * editar/excluir (antes só os totais eram). Edição preserva os metadados bancários (Etapa 2.1).
 */
import {
  act,
  fireEvent,
  render,
  screen,
  waitFor,
  within,
} from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import type { TransactionResponse } from "@/services/finance/transactionService";
import { ApiTransportError } from "@/utils/common/httpError";
import * as toastUtils from "@/utils/common/toastUtils";
import FinancialLaunchesPage from "./page";

const svc = {
  getAllTransactions: vi.fn(),
  getTotalRevenueForCurrentMonth: vi.fn(),
  getTotalExpensesForCurrentMonth: vi.fn(),
  getTotalBalanceForCurrentMonth: vi.fn(),
  getAllCategories: vi.fn(),
  updateTransaction: vi.fn(),
  deleteTransaction: vi.fn(),
};

vi.mock("@/services/finance/transactionService", () => ({
  transactionService: new Proxy(
    {},
    { get: (_t, key: string) => (svc as Record<string, unknown>)[key] },
  ),
}));
vi.mock("@/hooks/finance/useStatementImport", () => ({
  useStatementImport: () =>
    new Proxy(
      {
        extratos: { isGenerating: false, sicoobResult: null, bbResult: null },
      } as Record<string, unknown>,
      { get: (t, k: string) => (k in t ? t[k] : vi.fn()) },
    ),
}));
vi.mock("@/components/auth/RoleGuard", () => ({
  default: ({ children }: { children: React.ReactNode }) => <>{children}</>,
}));
vi.mock("@/utils/common/toastUtils", () => ({
  showError: vi.fn(),
  showSuccess: vi.fn(),
  showInfo: vi.fn(),
}));

function tx(over: Partial<TransactionResponse> = {}): TransactionResponse {
  return {
    id: 7,
    document: "DOC-77",
    history: "Pix recebido de cliente",
    category: "VENDAS_PIX",
    transactionType: "CREDITO",
    transactionDate: "2026-12-01",
    amount: 150.5,
    bank: "BANCO_DO_BRASIL",
    codHistory: "2606",
    batch: "00012",
    sourceAgency: "1234",
    ...over,
  };
}

function page(content: TransactionResponse[]) {
  return {
    content,
    totalElements: content.length,
    totalPages: 1,
    number: 0,
    size: 20,
    first: true,
    last: true,
  };
}

function okTotals(revenue = 1500, expenses = 400, balance = 1100) {
  svc.getTotalRevenueForCurrentMonth.mockResolvedValue(revenue);
  svc.getTotalExpensesForCurrentMonth.mockResolvedValue(expenses);
  svc.getTotalBalanceForCurrentMonth.mockResolvedValue(balance);
}

function card(title: string) {
  return screen.getByText(title).closest("div")?.parentElement as HTMLElement;
}

beforeEach(() => {
  vi.useFakeTimers({ toFake: ["Date"] });
  vi.setSystemTime(new Date("2026-12-17T15:00:00Z"));
  for (const fn of Object.values(svc)) fn.mockReset();
  svc.getAllCategories.mockResolvedValue(["VENDAS_PIX", "OUTROS"]);
  vi.spyOn(console, "error").mockImplementation(() => {});
  vi.stubGlobal("alert", vi.fn());
});

afterEach(() => {
  vi.useRealTimers();
});

describe("lançamentos: dados reais", () => {
  it("mostra totais, período e linhas com a data civil exata", async () => {
    okTotals();
    svc.getAllTransactions.mockResolvedValue(page([tx()]));
    render(<FinancialLaunchesPage />);

    await waitFor(() =>
      expect(
        screen.getAllByText(/Pix recebido de cliente/).length,
      ).toBeGreaterThan(0),
    );
    expect(
      within(card("Total de Entradas")).getByText(/R\$\s*1\.500,00/),
    ).toBeTruthy();
    expect(
      within(card("Total de Saídas")).getByText(/R\$\s*400,00/),
    ).toBeTruthy();
    // Período do mês corrente de Brasília, até hoje (a API do BB recusa datas futuras).
    expect(
      within(card("Total de Entradas")).getByText(
        /01\/12\/2026 a 17\/12\/2026/,
      ),
    ).toBeTruthy();
    // Data da linha: 2026-12-01 => 01/12/2026 (antes de FRONT-007 podia sair 30/11).
    expect(screen.getAllByText(/01\/12\/2026/).length).toBeGreaterThan(1);
    // 3º argumento: `AbortSignal` da consulta (cancelamento ao trocar o período / desmontar).
    expect(svc.getTotalRevenueForCurrentMonth).toHaveBeenCalledWith(
      "2026-12-01",
      "2026-12-17",
      expect.any(AbortSignal),
    );
  });

  it("valores nulos e opcionais não quebram a linha", async () => {
    okTotals();
    svc.getAllTransactions.mockResolvedValue(
      page([
        tx({
          document: null,
          codHistory: null,
          batch: null,
          sourceAgency: null,
        }),
      ]),
    );
    render(<FinancialLaunchesPage />);

    await waitFor(() =>
      expect(
        screen.getAllByText(/Pix recebido de cliente/).length,
      ).toBeGreaterThan(0),
    );
  });

  it("backend informa zero: mostra R$ 0,00 (é dado real) e a lista vazia diz 'Nenhum lançamento'", async () => {
    okTotals(0, 0, 0);
    svc.getAllTransactions.mockResolvedValue(page([]));
    render(<FinancialLaunchesPage />);

    await screen.findByText("Nenhum lançamento encontrado.");
    expect(
      within(card("Total de Entradas")).getByText(/R\$\s*0,00/),
    ).toBeTruthy();
  });
});

describe("lançamentos: carregando e erro", () => {
  it("carregando: nenhum valor monetário nem 'Nenhum lançamento'", async () => {
    svc.getTotalRevenueForCurrentMonth.mockReturnValue(new Promise(() => {}));
    svc.getAllTransactions.mockReturnValue(new Promise(() => {}));
    const { container } = render(<FinancialLaunchesPage />);

    await new Promise((r) => setTimeout(r, 400)); // passa o debounce de 300 ms
    expect(container.textContent).not.toMatch(/R\$\s*0,00/);
    expect(screen.queryByText("Nenhum lançamento encontrado.")).toBeNull();
  });

  it("REGRESSÃO: erro nos totais aparece como 'Erro', nunca como R$ 0,00", async () => {
    svc.getTotalRevenueForCurrentMonth.mockRejectedValue(new Error("HTTP 502"));
    svc.getAllTransactions.mockResolvedValue(page([tx()]));
    const { container } = render(<FinancialLaunchesPage />);

    await waitFor(() => expect(screen.getAllByText("Erro").length).toBe(3));
    // Mesmo depois da consulta da lista terminar (que antes apagava o erro do hook compartilhado).
    await waitFor(() =>
      expect(
        screen.getAllByText(/Pix recebido de cliente/).length,
      ).toBeGreaterThan(0),
    );
    expect(screen.getAllByText("Erro").length).toBe(3);
    expect(container.textContent).not.toMatch(/R\$\s*0,00/);
  });

  it("REGRESSÃO: erro na lista aparece como erro, nunca como 'Nenhum lançamento encontrado'", async () => {
    okTotals();
    svc.getAllTransactions.mockRejectedValue(new Error("HTTP 500 ao listar"));
    render(<FinancialLaunchesPage />);

    await screen.findByText(/Erro ao carregar lançamentos/);
    expect(screen.queryByText("Nenhum lançamento encontrado.")).toBeNull();
    // Mesmo com os totais carregando normalmente depois (que limpariam o erro do hook).
    await waitFor(() =>
      expect(
        within(card("Total de Entradas")).getByText(/R\$\s*1\.500,00/),
      ).toBeTruthy(),
    );
    expect(screen.getByText(/Erro ao carregar lançamentos/)).toBeTruthy();
  });

  it("depois do erro, uma nova consulta com sucesso limpa o erro", async () => {
    okTotals();
    svc.getAllTransactions.mockRejectedValueOnce(new Error("HTTP 500"));
    svc.getAllTransactions.mockResolvedValue(page([tx()]));
    render(<FinancialLaunchesPage />);
    await screen.findByText(/Erro ao carregar lançamentos/);

    fireEvent.change(screen.getByPlaceholderText(/Buscar por histórico/), {
      target: { value: "pix" },
    });
    await waitFor(() =>
      expect(
        screen.getAllByText(/Pix recebido de cliente/).length,
      ).toBeGreaterThan(0),
    );
    expect(screen.queryByText(/Erro ao carregar lançamentos/)).toBeNull();
  });
});

describe("lançamentos: edição e exclusão", () => {
  async function openEdit() {
    okTotals();
    svc.getAllTransactions.mockResolvedValue(page([tx()]));
    render(<FinancialLaunchesPage />);
    await waitFor(() =>
      expect(
        screen.getAllByLabelText("Editar lançamento").length,
      ).toBeGreaterThan(0),
    );
    fireEvent.click(screen.getAllByLabelText("Editar lançamento")[0]);
    await screen.findByText("Editar Lançamento");
  }

  it("salvar sem mexer nos metadados preserva codHistory, batch e sourceAgency e a data civil", async () => {
    svc.updateTransaction.mockResolvedValue(tx());
    await openEdit();

    fireEvent.click(screen.getByRole("button", { name: /salvar alterações/i }));

    await waitFor(() => expect(svc.updateTransaction).toHaveBeenCalledTimes(1));
    const [id, payload] = svc.updateTransaction.mock.calls[0];
    expect(id).toBe(7);
    expect(payload).toMatchObject({
      codHistory: "2606",
      batch: "00012",
      sourceAgency: "1234",
      transactionDate: "2026-12-01",
      amount: 150.5,
      document: "DOC-77",
      transactionType: "CREDITO",
    });
  });

  it("REGRESSÃO: depois de salvar, a LISTA e os totais são recarregados", async () => {
    svc.updateTransaction.mockResolvedValue(tx());
    await openEdit();
    const listBefore = svc.getAllTransactions.mock.calls.length;
    const totalsBefore = svc.getTotalRevenueForCurrentMonth.mock.calls.length;

    fireEvent.click(screen.getByRole("button", { name: /salvar alterações/i }));

    await waitFor(() =>
      expect(svc.getAllTransactions.mock.calls.length).toBeGreaterThan(
        listBefore,
      ),
    );
    expect(
      svc.getTotalRevenueForCurrentMonth.mock.calls.length,
    ).toBeGreaterThan(totalsBefore);
  });

  it("edição que falha mantém o modal aberto e não recarrega nada", async () => {
    svc.updateTransaction.mockRejectedValue(new Error("HTTP 400"));
    await openEdit();
    const listBefore = svc.getAllTransactions.mock.calls.length;

    fireEvent.click(screen.getByRole("button", { name: /salvar alterações/i }));

    // Feedback pelo sistema de toasts (FRONT-020), nunca por `alert()` do navegador.
    await waitFor(() =>
      expect(toastUtils.showError).toHaveBeenCalledWith(
        expect.stringContaining("Erro ao atualizar lançamento"),
      ),
    );
    expect(globalThis.alert).not.toHaveBeenCalled();
    expect(toastUtils.showSuccess).not.toHaveBeenCalled();
    expect(screen.getByText("Editar Lançamento")).toBeTruthy();
    expect(svc.getAllTransactions.mock.calls.length).toBe(listBefore);
  });

  it("REGRESSÃO: excluir recarrega a lista (a linha excluída some)", async () => {
    okTotals();
    svc.getAllTransactions.mockResolvedValueOnce(page([tx()]));
    svc.getAllTransactions.mockResolvedValue(page([]));
    svc.deleteTransaction.mockResolvedValue(undefined);
    render(<FinancialLaunchesPage />);
    await waitFor(() =>
      expect(
        screen.getAllByLabelText("Excluir lançamento").length,
      ).toBeGreaterThan(0),
    );

    fireEvent.click(screen.getAllByLabelText("Excluir lançamento")[0]);
    fireEvent.click(await screen.findByRole("button", { name: "Confirmar" }));

    await screen.findByText("Nenhum lançamento encontrado.");
    expect(svc.deleteTransaction).toHaveBeenCalledWith(7);
  });
});

describe("lançamentos: feedback ao usuário (FRONT-020)", () => {
  async function openEditModal() {
    okTotals();
    svc.getAllTransactions.mockResolvedValue(page([tx()]));
    render(<FinancialLaunchesPage />);
    await waitFor(() =>
      expect(
        screen.getAllByLabelText("Editar lançamento").length,
      ).toBeGreaterThan(0),
    );
    fireEvent.click(screen.getAllByLabelText("Editar lançamento")[0]);
    await screen.findByText("Editar Lançamento");
  }

  beforeEach(() => {
    vi.mocked(toastUtils.showError).mockClear();
    vi.mocked(toastUtils.showSuccess).mockClear();
  });

  it("edição bem-sucedida: UM toast de sucesso, o modal fecha e nenhum alert()", async () => {
    svc.updateTransaction.mockResolvedValue(tx());
    await openEditModal();

    fireEvent.click(screen.getByRole("button", { name: /salvar alterações/i }));

    await waitFor(() =>
      expect(toastUtils.showSuccess).toHaveBeenCalledWith(
        "Lançamento atualizado com sucesso!",
      ),
    );
    expect(toastUtils.showSuccess).toHaveBeenCalledTimes(1);
    expect(toastUtils.showError).not.toHaveBeenCalled();
    expect(globalThis.alert).not.toHaveBeenCalled();
    await waitFor(() =>
      expect(screen.queryByText("Editar Lançamento")).toBeNull(),
    );
  });

  it("edição com RESULTADO INCERTO: pede verificação, não manda repetir, UM toast e UMA chamada", async () => {
    svc.updateTransaction.mockRejectedValue(
      new ApiTransportError("timeout", "PUT"),
    );
    await openEditModal();

    fireEvent.click(screen.getByRole("button", { name: /salvar alterações/i }));

    await waitFor(() => expect(toastUtils.showError).toHaveBeenCalled());
    const message = vi.mocked(toastUtils.showError).mock.calls[0][0];
    expect(message).toMatch(/confirmar se a opera/i);
    expect(message).not.toMatch(/tente novamente/i);
    expect(toastUtils.showError).toHaveBeenCalledTimes(1);
    expect(svc.updateTransaction).toHaveBeenCalledTimes(1);
    expect(globalThis.alert).not.toHaveBeenCalled();
  });

  it("edição com erro HTTP: a mensagem do backend aparece no toast", async () => {
    const { ApiError } = await import("@/utils/common/httpError");
    svc.updateTransaction.mockRejectedValue(
      new ApiError("Categoria inválida", 400, { fromBackend: true }),
    );
    await openEditModal();

    fireEvent.click(screen.getByRole("button", { name: /salvar alterações/i }));

    await waitFor(() =>
      expect(toastUtils.showError).toHaveBeenCalledWith(
        "Erro ao atualizar lançamento: Categoria inválida",
      ),
    );
  });

  it("exclusão: CANCELAR a confirmação não exclui nem notifica", async () => {
    okTotals();
    svc.getAllTransactions.mockResolvedValue(page([tx()]));
    render(<FinancialLaunchesPage />);
    await waitFor(() =>
      expect(
        screen.getAllByLabelText("Excluir lançamento").length,
      ).toBeGreaterThan(0),
    );

    fireEvent.click(screen.getAllByLabelText("Excluir lançamento")[0]);
    fireEvent.click(await screen.findByRole("button", { name: "Cancelar" }));

    expect(svc.deleteTransaction).not.toHaveBeenCalled();
    expect(toastUtils.showSuccess).not.toHaveBeenCalled();
    expect(toastUtils.showError).not.toHaveBeenCalled();
    expect(screen.queryByRole("button", { name: "Confirmar" })).toBeNull();
  });

  it("exclusão confirmada: UM toast de sucesso", async () => {
    okTotals();
    svc.getAllTransactions.mockResolvedValue(page([tx()]));
    svc.deleteTransaction.mockResolvedValue(undefined);
    render(<FinancialLaunchesPage />);
    await waitFor(() =>
      expect(
        screen.getAllByLabelText("Excluir lançamento").length,
      ).toBeGreaterThan(0),
    );

    fireEvent.click(screen.getAllByLabelText("Excluir lançamento")[0]);
    fireEvent.click(await screen.findByRole("button", { name: "Confirmar" }));

    await waitFor(() =>
      expect(toastUtils.showSuccess).toHaveBeenCalledWith(
        "Lançamento excluído com sucesso!",
      ),
    );
    expect(toastUtils.showSuccess).toHaveBeenCalledTimes(1);
  });

  it("exclusão sem resposta (rede): resultado incerto, sem sucesso falso e sem reenvio", async () => {
    okTotals();
    svc.getAllTransactions.mockResolvedValue(page([tx()]));
    svc.deleteTransaction.mockRejectedValue(
      new ApiTransportError(
        "network",
        "DELETE",
        new TypeError("Failed to fetch"),
      ),
    );
    render(<FinancialLaunchesPage />);
    await waitFor(() =>
      expect(
        screen.getAllByLabelText("Excluir lançamento").length,
      ).toBeGreaterThan(0),
    );

    fireEvent.click(screen.getAllByLabelText("Excluir lançamento")[0]);
    fireEvent.click(await screen.findByRole("button", { name: "Confirmar" }));

    await waitFor(() => expect(toastUtils.showError).toHaveBeenCalled());
    expect(vi.mocked(toastUtils.showError).mock.calls[0][0]).toMatch(
      /confirmar se a opera/i,
    );
    expect(toastUtils.showSuccess).not.toHaveBeenCalled();
    expect(svc.deleteTransaction).toHaveBeenCalledTimes(1);
  });
});

describe("lançamentos: consultas fora de ordem (FRONT-022)", () => {
  it("a resposta lenta do filtro ANTIGO chega depois e NÃO sobrescreve a lista do filtro novo", async () => {
    okTotals();
    let releaseOld!: (value: ReturnType<typeof page>) => void;
    const oldResponse = new Promise<ReturnType<typeof page>>((resolve) => {
      releaseOld = resolve;
    });
    svc.getAllTransactions
      .mockReturnValueOnce(oldResponse) // consulta inicial: lenta
      .mockResolvedValue(
        page([tx({ id: 2, history: "Resultado do filtro NOVO" })]),
      );
    render(<FinancialLaunchesPage />);
    await waitFor(() =>
      expect(svc.getAllTransactions).toHaveBeenCalledTimes(1),
    );

    // O usuário muda o filtro enquanto a primeira consulta ainda está pendente.
    fireEvent.change(
      screen.getByPlaceholderText("Buscar por histórico ou categoria..."),
      { target: { value: "novo" } },
    );
    await waitFor(() =>
      expect(
        screen.getAllByText(/Resultado do filtro NOVO/).length,
      ).toBeGreaterThan(0),
    );

    // Agora a resposta velha chega, tarde demais.
    await act(async () => {
      releaseOld(page([tx({ id: 1, history: "Resultado do filtro ANTIGO" })]));
      await Promise.resolve();
    });

    expect(screen.queryByText(/Resultado do filtro ANTIGO/)).toBeNull();
    expect(
      screen.getAllByText(/Resultado do filtro NOVO/).length,
    ).toBeGreaterThan(0);
  });

  it("falha de consulta por timeout aparece como erro de tempo, não como 'nenhum lançamento'", async () => {
    okTotals();
    svc.getAllTransactions.mockRejectedValue(
      new ApiTransportError("timeout", "GET"),
    );
    render(<FinancialLaunchesPage />);

    await screen.findByText(/demorou demais/i);
    expect(screen.queryByText("Nenhum lançamento encontrado.")).toBeNull();
  });

  it("falha de consulta por rede aparece como erro de conexão", async () => {
    okTotals();
    svc.getAllTransactions.mockRejectedValue(
      new ApiTransportError("network", "GET", new TypeError("Failed to fetch")),
    );
    render(<FinancialLaunchesPage />);

    await screen.findByText(/conectar ao servidor/i);
  });

  it("consulta cancelada (AbortError) não é exibida como falha", async () => {
    okTotals();
    svc.getAllTransactions.mockRejectedValue(
      new DOMException("cancelada", "AbortError"),
    );
    render(<FinancialLaunchesPage />);
    await waitFor(() => expect(svc.getAllTransactions).toHaveBeenCalled());

    // Cancelamento intencional nunca é apresentado como falha de comunicação.
    expect(
      screen.queryByText(
        /conectar ao servidor|demorou demais|não foi possível|operação cancelada/i,
      ),
    ).toBeNull();
  });
});
