/**
 * FRONT-007 nos pontos de uso: cada tela que antes montava datas com `new Date("YYYY-MM-DD")`,
 * `toISOString()` ou componentes locais agora tem de mostrar/enviar o MESMO dia civil, em qualquer
 * fuso do processo (a suíte roda em America/Sao_Paulo e em UTC) e perto da meia-noite de Brasília.
 *
 * Instante de referência recorrente: 2026-12-18T02:30:00Z = 23:30 de 17/12/2026 em Brasília
 * (já é dia 18 em UTC). É onde `toISOString()` erra um dia.
 */
import { fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { daysUntil, formatDate } from "@/app/(shell)/comercio/boletos/shared";
import { deriveStatusFromBillet } from "@/components/modules/purchase/combined-scores/useCombinedScores";
import { transactionService } from "@/services/finance/transactionService";
import type { BilletResponse } from "@/types/billet/billetType";
import {
  gerarTextoReferencia,
  getMesAnoAnteriorPadrao,
  getPeriodoPadrao,
} from "@/utils/notification/notificationReferenceText";

const LATE_EVENING_SP = "2026-12-18T02:30:00Z"; // 23:30 de 17/12 em Brasília
const AFTER_MIDNIGHT_SP = "2026-12-18T03:30:00Z"; // 00:30 de 18/12 em Brasília

beforeEach(() => {
  vi.useFakeTimers({ toFake: ["Date"] });
});

afterEach(() => {
  vi.useRealTimers();
});

describe("boletos: formatDate / daysUntil", () => {
  it("formatDate não desloca a data de vencimento (LocalDate)", () => {
    expect(formatDate("2026-12-17")).toBe("17/12/2026");
    expect(formatDate("2026-01-01")).toBe("01/01/2026");
    expect(formatDate("2026-12-17T00:00:00")).toBe("17/12/2026");
  });

  it("formatDate: ausente e inválida", () => {
    expect(formatDate(null)).toBe("Não definida");
    expect(formatDate(undefined)).toBe("Não definida");
    expect(formatDate("lixo")).toBe("lixo");
  });

  it("daysUntil usa o dia de Brasília: 23:30 de 17/12 e vencimento em 17/12 => 0 dias", () => {
    vi.setSystemTime(new Date(LATE_EVENING_SP));
    expect(daysUntil("2026-12-17")).toBe(0);
    expect(daysUntil("2026-12-18")).toBe(1);
    expect(daysUntil("2026-12-16")).toBe(-1);
  });

  it("daysUntil depois da meia-noite de Brasília já é o dia seguinte", () => {
    vi.setSystemTime(new Date(AFTER_MIDNIGHT_SP));
    expect(daysUntil("2026-12-17")).toBe(-1);
    expect(daysUntil("2026-12-18")).toBe(0);
  });

  it("daysUntil atravessa mês, ano e fevereiro bissexto", () => {
    vi.setSystemTime(new Date("2026-12-31T15:00:00Z"));
    expect(daysUntil("2027-01-01")).toBe(1);
    vi.setSystemTime(new Date("2028-02-28T15:00:00Z"));
    expect(daysUntil("2028-03-01")).toBe(2);
  });

  it("daysUntil: ausente ou inválida => null (não vira 0 nem NaN)", () => {
    expect(daysUntil(null)).toBeNull();
    expect(daysUntil("")).toBeNull();
    expect(daysUntil("2026-02-30")).toBeNull();
    expect(daysUntil("xx")).toBeNull();
  });
});

describe("status do boleto (vencimento é data civil)", () => {
  const billet = (over: Partial<BilletResponse>): BilletResponse => ({
    nomePagador: "x",
    dataEmissao: "2026-12-01",
    dataVencimento: "2026-12-17",
    seuNumero: "1",
    nossoNumero: "1",
    situacaoBoleto: "EM ABERTO",
    valor: 10,
    combinedScoreId: 1,
    ...over,
  });

  it("REGRESSÃO: no próprio dia do vencimento o boleto ainda NÃO está vencido", () => {
    // Antes: new Date("2026-12-17") (00:00Z) < new Date() => marcava OVERDUE já a partir das 21h
    // de 16/12 em Brasília.
    vi.setSystemTime(new Date("2026-12-17T15:00:00Z"));
    expect(deriveStatusFromBillet("PENDING", billet({}))).toBe("PENDING");
    vi.setSystemTime(new Date(LATE_EVENING_SP));
    expect(deriveStatusFromBillet("PENDING", billet({}))).toBe("PENDING");
  });

  it("não marca vencido ainda na véspera à noite (21h–24h de Brasília)", () => {
    vi.setSystemTime(new Date("2026-12-17T01:00:00Z")); // 22:00 de 16/12 em Brasília
    expect(deriveStatusFromBillet("PENDING", billet({}))).toBe("PENDING");
  });

  it("vencido a partir do dia seguinte (00:00 de Brasília)", () => {
    vi.setSystemTime(new Date(AFTER_MIDNIGHT_SP));
    expect(deriveStatusFromBillet("PENDING", billet({}))).toBe("OVERDUE");
  });

  it("vencimento inválido preserva o status atual (não inventa vencido)", () => {
    vi.setSystemTime(new Date("2026-12-17T15:00:00Z"));
    expect(
      deriveStatusFromBillet("PENDING", billet({ dataVencimento: "xx" })),
    ).toBe("PENDING");
  });

  it("pago e cancelado independem da data", () => {
    vi.setSystemTime(new Date(AFTER_MIDNIGHT_SP));
    expect(
      deriveStatusFromBillet(
        "PENDING",
        billet({ situacaoBoleto: "LIQUIDADO" }),
      ),
    ).toBe("PAID");
    expect(
      deriveStatusFromBillet("PENDING", billet({ situacaoBoleto: "BAIXADO" })),
    ).toBe("CANCELLED");
  });
});

describe("texto de referência das notificações", () => {
  it("mês padrão é o anterior ao de hoje em Brasília", () => {
    vi.setSystemTime(new Date("2026-12-17T15:00:00Z"));
    expect(getMesAnoAnteriorPadrao()).toEqual({ mes: 11, ano: 2026 });
  });

  it("em janeiro volta para dezembro do ano anterior", () => {
    vi.setSystemTime(new Date("2027-01-10T15:00:00Z"));
    expect(getMesAnoAnteriorPadrao()).toEqual({ mes: 12, ano: 2026 });
  });

  it("23:30 de 31/12 em Brasília (já é 01/01 em UTC) ainda é dezembro de 2026", () => {
    vi.setSystemTime(new Date("2027-01-01T02:30:00Z"));
    expect(getMesAnoAnteriorPadrao()).toEqual({ mes: 11, ano: 2026 });
  });

  it("período padrão: últimos 7 dias incluindo hoje, em Brasília", () => {
    vi.setSystemTime(new Date(LATE_EVENING_SP));
    expect(getPeriodoPadrao()).toEqual({
      dataInicial: "2026-12-11",
      dataFinal: "2026-12-17",
    });
  });

  it("período padrão atravessa a virada de ano", () => {
    vi.setSystemTime(new Date("2027-01-03T15:00:00Z"));
    expect(getPeriodoPadrao()).toEqual({
      dataInicial: "2026-12-28",
      dataFinal: "2027-01-03",
    });
  });

  it("texto por período mostra os dias exatos, sem deslocar", () => {
    expect(
      gerarTextoReferencia("periodo", 11, 2026, "2026-12-01", "2026-12-31"),
    ).toBe(
      "Encaminhamos as informações referentes ao pedido realizado no período de 01 de dezembro a 31 de dezembro.",
    );
  });

  it("texto por mês", () => {
    expect(gerarTextoReferencia("mes", 11, 2026, "", "")).toContain(
      "novembro de 2026",
    );
  });
});

describe("transactionService.getDateRange (mês corrente de Brasília)", () => {
  it("sem datas: primeiro e último dia do mês", () => {
    vi.setSystemTime(new Date("2026-12-17T15:00:00Z"));
    expect(transactionService.getDateRange()).toEqual({
      startDate: "2026-12-01",
      endDate: "2026-12-31",
    });
  });

  it("23:30 de 31/12 em Brasília não vira janeiro", () => {
    vi.setSystemTime(new Date("2027-01-01T02:30:00Z"));
    expect(transactionService.getDateRange()).toEqual({
      startDate: "2026-12-01",
      endDate: "2026-12-31",
    });
  });

  it("fevereiro bissexto", () => {
    vi.setSystemTime(new Date("2028-02-10T15:00:00Z"));
    expect(transactionService.getDateRange().endDate).toBe("2028-02-29");
  });

  it("datas informadas passam sem alteração", () => {
    expect(transactionService.getDateRange("2026-11-05", "2026-11-20")).toEqual(
      {
        startDate: "2026-11-05",
        endDate: "2026-11-20",
      },
    );
  });
});

describe("CriarAgrupamentoModal: períodos e validação", () => {
  const createCombinedScore = vi.fn();
  const showError = vi.fn();

  beforeEach(() => {
    createCombinedScore.mockReset().mockResolvedValue(undefined);
    showError.mockReset();
    vi.resetModules();
    vi.doMock("@/hooks/purchase/useCombinedScore", () => ({
      useCombinedScore: () => ({ createCombinedScore }),
    }));
    vi.doMock("@/utils/common/toastUtils", () => ({
      showError: (...a: unknown[]) => showError(...a),
      showSuccess: vi.fn(),
    }));
  });

  afterEach(() => {
    vi.doUnmock("@/hooks/purchase/useCombinedScore");
    vi.doUnmock("@/utils/common/toastUtils");
  });

  async function openModal() {
    const { default: Modal } = await import(
      "@/components/modals/purchase/CriarAgrupamentoModal"
    );
    render(<Modal clientId={7} onClose={vi.fn()} />);
    return {
      type: screen.getByLabelText("Tipo de Agrupamento") as HTMLSelectElement,
      start: screen.getByLabelText("Data Inicial") as HTMLInputElement,
      end: screen.getByLabelText("Data Final") as HTMLInputElement,
      confirmedAt: screen.getByLabelText(
        "Data de Confirmação",
      ) as HTMLInputElement,
      confirm: screen.getByRole("button", { name: /criar|confirmar/i }),
    };
  }

  it("padrão: de hoje (Brasília) até o último dia do mês", async () => {
    vi.setSystemTime(new Date(LATE_EVENING_SP));
    const ui = await openModal();
    expect(ui.start.value).toBe("2026-12-17");
    expect(ui.end.value).toBe("2026-12-31");
    expect(ui.confirmedAt.value).toBe("2026-12-17");
  });

  it("23:30 de 31/12: hoje continua sendo 31/12, não 01/01", async () => {
    vi.setSystemTime(new Date("2027-01-01T02:30:00Z"));
    const ui = await openModal();
    expect(ui.start.value).toBe("2026-12-31");
    expect(ui.end.value).toBe("2026-12-31");
  });

  it("'Semanal': segunda a SÁBADO da semana passada", async () => {
    vi.setSystemTime(new Date("2026-12-17T15:00:00Z"));
    const ui = await openModal();
    fireEvent.change(ui.type, { target: { value: "week" } });
    await waitFor(() => expect(ui.start.value).toBe("2026-12-07"));
    expect(ui.end.value).toBe("2026-12-12");
    expect(screen.getByText(/07\/12\/2026 até 12\/12\/2026/)).toBeTruthy();
  });

  it("'Mensal': mês passado completo", async () => {
    vi.setSystemTime(new Date("2026-12-17T15:00:00Z"));
    const ui = await openModal();
    fireEvent.change(ui.type, { target: { value: "month" } });
    await waitFor(() => expect(ui.start.value).toBe("2026-11-01"));
    expect(ui.end.value).toBe("2026-11-30");
    expect(screen.getByText(/01\/11\/2026 até 30\/11\/2026/)).toBeTruthy();
  });

  it("o período exibido é o dia digitado, sem deslocar (regressão do new Date('2026/12/17'))", async () => {
    vi.setSystemTime(new Date("2026-12-17T15:00:00Z"));
    const ui = await openModal();
    fireEvent.change(ui.start, { target: { value: "2026-12-01" } });
    fireEvent.change(ui.end, { target: { value: "2026-12-31" } });
    expect(screen.getByText(/01\/12\/2026 até 31\/12\/2026/)).toBeTruthy();
  });

  it("início posterior ao fim é recusado e nada é enviado", async () => {
    vi.setSystemTime(new Date("2026-12-17T15:00:00Z"));
    const ui = await openModal();
    fireEvent.change(ui.start, { target: { value: "2026-12-20" } });
    fireEvent.change(ui.end, { target: { value: "2026-12-10" } });
    fireEvent.click(ui.confirm);

    await waitFor(() => expect(showError).toHaveBeenCalled());
    expect(showError.mock.calls[0][0]).toMatch(/posterior/i);
    expect(createCombinedScore).not.toHaveBeenCalled();
  });

  it("início == fim é válido (intervalo inclusivo) e as strings seguem idênticas na requisição", async () => {
    vi.setSystemTime(new Date("2026-12-17T15:00:00Z"));
    const ui = await openModal();
    fireEvent.change(ui.start, { target: { value: "2026-12-10" } });
    fireEvent.change(ui.end, { target: { value: "2026-12-10" } });
    fireEvent.click(ui.confirm);

    await waitFor(() => expect(createCombinedScore).toHaveBeenCalledTimes(1));
    expect(createCombinedScore).toHaveBeenCalledWith({
      clientId: 7,
      startDate: "2026-12-10",
      endDate: "2026-12-10",
      confirmedAt: "2026-12-17",
    });
    expect(showError).not.toHaveBeenCalled();
  });

  it("data vazia é recusada com mensagem, sem enviar", async () => {
    vi.setSystemTime(new Date("2026-12-17T15:00:00Z"));
    const ui = await openModal();
    fireEvent.change(ui.end, { target: { value: "" } });
    fireEvent.click(ui.confirm);

    await waitFor(() => expect(showError).toHaveBeenCalled());
    expect(createCombinedScore).not.toHaveBeenCalled();
  });
});
