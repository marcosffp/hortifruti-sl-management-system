/**
 * FRONT-014 — o resumo financeiro nunca mostra "R$ 0,00" / "0,00%" como se fossem o resultado do
 * período quando, na verdade, a consulta ainda não terminou, falhou ou veio vazia de totais.
 * Zero só aparece quando o backend informa zero.
 */
import { render, screen, waitFor } from "@testing-library/react";
import { beforeEach, describe, expect, it, vi } from "vitest";
import type { DashboardData } from "@/services/dashboard/dashboardService";

const getDashboardData = vi.fn();

vi.mock("@/services/dashboard/dashboardService", () => ({
  dashboardService: {
    getDashboardData: (...a: unknown[]) => getDashboardData(...a),
  },
}));

// Os gráficos usam <canvas> (indisponível no jsdom) e não são o objeto deste teste.
for (const name of [
  "CashFlowLineChart",
  "CategoryDistributionChart",
  "CategoryRankingList",
  "RevenueByTypeChart",
  "SalesFlowChart",
  "TopProductsByQuantityChart",
  "TopProductsList",
  "CashFlowFilters",
]) {
  vi.doMock(`@/components/modules/cash-flow/${name}`, () => ({
    default: () => <div data-testid={name} />,
  }));
}

function data(over: Partial<DashboardData> = {}): DashboardData {
  return {
    Totais: { TotalReceita: 1000, TotalCusto: -400, MargemLucro: 60 },
    ReceitasPorTipo: { VendasCartao: 0, VendasPix: 0 },
    FluxoDeCaixa: {},
    PorcentagemPorCategoria: {},
    RankingCategoriasGastos: [],
    "Fluxo de Vendas": {},
    "Produtos em Alta": [],
    Top10ProdutosPorQuantidade: [],
    ...over,
  };
}

async function renderCashFlow() {
  vi.resetModules();
  const { default: Component } = await import("./CashFlow");
  return render(
    <Component
      startDate="2026-12-01"
      endDate="2026-12-31"
      setStartDate={vi.fn()}
      setEndDate={vi.fn()}
    />,
  );
}

beforeEach(() => {
  getDashboardData.mockReset();
  vi.spyOn(console, "error").mockImplementation(() => {});
});

describe("CashFlow / Resumo Financeiro", () => {
  it("dados reais são apresentados corretamente", async () => {
    getDashboardData.mockResolvedValue(data());
    await renderCashFlow();

    expect(await screen.findByText("Resumo Financeiro")).toBeTruthy();
    expect(screen.getByText(/R\$\s*1\.000,00/)).toBeTruthy(); // receita
    expect(screen.getByText(/R\$\s*400,00/)).toBeTruthy(); // custo (módulo)
    expect(screen.getByText("60.00%")).toBeTruthy();
    expect(screen.getByText(/R\$\s*600,00/)).toBeTruthy(); // saldo = receita - |custo|
  });

  it("REGRESSÃO: o PRIMEIRO frame (antes de qualquer efeito) já não mostra R$ 0,00", async () => {
    // `render()` do Testing Library já executa os efeitos; `renderToString` mostra o primeiro
    // commit, que é onde o resumo aparecia com zeros antes de a busca começar.
    getDashboardData.mockReturnValue(new Promise(() => {}));
    vi.resetModules();
    const { renderToString } = await import("react-dom/server");
    const { default: Component } = await import("./CashFlow");
    const html = renderToString(
      <Component
        startDate="2026-12-01"
        endDate="2026-12-31"
        setStartDate={vi.fn()}
        setEndDate={vi.fn()}
      />,
    );

    expect(html).not.toMatch(/R\$/);
    expect(html).not.toMatch(/0[.,]00/);
    expect(html).not.toContain("Resumo Financeiro");
    expect(html).toContain("animate-spin");
  });

  it("carregando: não mostra nenhum valor, nem zero", async () => {
    getDashboardData.mockReturnValue(new Promise(() => {})); // nunca responde
    const view = await renderCashFlow();

    expect(screen.queryByText("Resumo Financeiro")).toBeNull();
    expect(view.container.textContent).not.toMatch(/R\$/);
    expect(view.container.textContent).not.toMatch(/0[.,]00/);
    expect(view.container.querySelector(".animate-spin")).not.toBeNull();
  });

  it("erro da API: mostra o erro e NENHUM valor (nem R$ 0,00)", async () => {
    getDashboardData.mockRejectedValue(
      new Error("Falha ao consultar o dashboard"),
    );
    const view = await renderCashFlow();

    await waitFor(() =>
      expect(screen.getByText(/Erro ao carregar dados/)).toBeTruthy(),
    );
    expect(view.container.textContent).not.toMatch(/R\$/);
    expect(screen.queryByText("Resumo Financeiro")).toBeNull();
  });

  it("zero informado pelo backend é mostrado como zero (é dado real)", async () => {
    getDashboardData.mockResolvedValue(
      data({ Totais: { TotalReceita: 0, TotalCusto: 0, MargemLucro: 0 } }),
    );
    await renderCashFlow();

    expect(await screen.findByText("Resumo Financeiro")).toBeTruthy();
    expect(screen.getAllByText(/R\$\s*0,00/).length).toBe(3); // receita, custo e saldo
    expect(screen.getByText("0.00%")).toBeTruthy();
  });

  it("resposta sem o bloco 'Totais': valores desconhecidos aparecem como '—', não como zero", async () => {
    getDashboardData.mockResolvedValue({} as DashboardData);
    const view = await renderCashFlow();

    expect(await screen.findByText("Resumo Financeiro")).toBeTruthy();
    expect(view.container.textContent).not.toMatch(/R\$/);
    expect(screen.getAllByText("—").length).toBe(4);
  });

  it("campos opcionais ausentes dentro de 'Totais' não quebram a tela", async () => {
    getDashboardData.mockResolvedValue({
      Totais: { TotalReceita: 250 },
    } as unknown as DashboardData);
    await renderCashFlow();

    expect(await screen.findByText("Resumo Financeiro")).toBeTruthy();
    expect(screen.getAllByText(/R\$\s*250,00/).length).toBe(2); // receita e saldo
  });

  it("resposta cancelada (null, sem erro) continua em carregamento e não exibe zeros", async () => {
    const abort = new DOMException("aborted", "AbortError");
    getDashboardData.mockRejectedValue(abort);
    const view = await renderCashFlow();

    await new Promise((r) => setTimeout(r, 20));
    expect(view.container.textContent).not.toMatch(/R\$/);
    expect(screen.queryByText(/Erro ao carregar/)).toBeNull();
  });
});
