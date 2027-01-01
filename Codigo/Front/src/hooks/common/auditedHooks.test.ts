/**
 * PEND-04 (Etapa 4.1): auditoria dos hooks restantes. Cada bloco cobre o defeito ENCONTRADO:
 * loading compartilhado, resposta antiga sobrescrevendo a nova, closure desatualizada,
 * atualização depois de desmontar e mensagem de resultado incerto perdida.
 */
import { act, renderHook } from "@testing-library/react";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { useClientForm } from "@/components/forms/client-form/useClientForm";
import { ApiTransportError, isAbortError } from "@/utils/common/httpError";
import { useBackup } from "../backup/useBackup";
import { useCieloRecebimentos } from "../cielo/useCieloRecebimentos";
import { useDashboard } from "../dashboard/useDashboard";
import { useBankBalance } from "../finance/useBankBalance";
import { useFreightConfig } from "../freight/useFreightConfig";
import { useReport } from "../invoice/useReport";
import { useCep } from "../maps/useCep";
import { useClient } from "../purchase/useClient";
import { useTabelaPrecoCliente } from "../purchase/useTabelaPrecoCliente";
import { useUpload } from "../purchase/useUpload";

const svc = vi.hoisted(() => ({
  bank: { getSaldoDisponivel: vi.fn() },
  dash: { getDashboardData: vi.fn() },
  cielo: { consultar: vi.fn() },
  cep: { consultarCep: vi.fn() },
  backup: { getStorage: vi.fn(), startBackup: vi.fn() },
  client: {
    getClientById: vi.fn(),
    getClientSummary: vi.fn(),
    getAllClientsForSelection: vi.fn(),
  },
  tabela: {
    buscarTabela: vi.fn(),
    listarPorCliente: vi.fn(),
    confirmarItem: vi.fn(),
    confirmarEmLote: vi.fn(),
    confirmarTabela: vi.fn(),
    marcarSemCorrespondencia: vi.fn(),
    duplicar: vi.fn(),
    importar: vi.fn(),
    exportarCsv: vi.fn(),
    exportarPdf: vi.fn(),
  },
  freight: { getFreightConfig: vi.fn(), updateFreightConfig: vi.fn() },
  report: { fetchMonthlyReport: vi.fn() },
  purchase: { uploadPurchases: vi.fn() },
}));
vi.mock("@/services/finance/bankBalanceService", () => ({
  bankBalanceService: svc.bank,
}));
vi.mock("@/services/dashboard/dashboardService", () => ({
  dashboardService: svc.dash,
}));
vi.mock("@/services/cielo/cieloService", () => ({ cieloService: svc.cielo }));
vi.mock("@/services/maps/cepService", () => ({ cepService: svc.cep }));
vi.mock("@/services/backup/backupService", () => ({
  backupService: svc.backup,
}));
vi.mock("@/services/purchase/clientService", () => ({
  clientService: svc.client,
}));
vi.mock("@/services/purchase/tabelaPrecoClienteService", () => ({
  tabelaPrecoClienteService: svc.tabela,
}));
vi.mock("@/services/freight/freightService", () => ({
  freightService: svc.freight,
}));
vi.mock("@/services/invoice/reportService", () => ({
  reportService: svc.report,
}));
vi.mock("@/services/purchase/purchaseService", () => ({
  purchaseService: svc.purchase,
}));
vi.mock("@/utils/common/fileDownload", async (orig) => ({
  ...(await orig<typeof import("@/utils/common/fileDownload")>()),
  downloadBlob: vi.fn(),
}));
vi.mock("@/utils/common/toastUtils", () => ({
  showError: vi.fn(),
  showSuccess: vi.fn(),
}));

function deferred<T>() {
  let resolve!: (v: T) => void;
  let reject!: (e: unknown) => void;
  const promise = new Promise<T>((res, rej) => {
    resolve = res;
    reject = rej;
  });
  return { promise, resolve, reject };
}

beforeEach(() => {
  vi.spyOn(console, "error").mockImplementation(() => {});
});

describe("useBankBalance", () => {
  const bal = (v: number) => ({
    saldoDisponivel: v,
    detalhado: true,
    consultadoEm: "x",
  });

  it("consulta inicial na montagem (uma só) e expõe o saldo", async () => {
    svc.bank.getSaldoDisponivel.mockResolvedValue(bal(10));
    const { result } = renderHook(() => useBankBalance());
    await act(async () => {});

    expect(svc.bank.getSaldoDisponivel).toHaveBeenCalledTimes(1);
    expect(result.current.balance?.saldoDisponivel).toBe(10);
    expect(result.current.isLoading).toBe(false);
  });

  it("refetch durante a consulta inicial: a antiga é cancelada e o saldo antigo NUNCA sobrescreve o novo", async () => {
    const first = deferred<ReturnType<typeof bal>>();
    svc.bank.getSaldoDisponivel
      .mockReturnValueOnce(first.promise)
      .mockResolvedValueOnce(bal(99));
    const { result } = renderHook(() => useBankBalance());

    await act(async () => {
      await result.current.refetch();
    });
    await act(async () => {
      first.resolve(bal(1)); // resposta velha chega depois
      await Promise.resolve();
    });

    expect(result.current.balance?.saldoDisponivel).toBe(99);
    expect(
      (svc.bank.getSaldoDisponivel.mock.calls[0][0] as AbortSignal).aborted,
    ).toBe(true);
    expect(result.current.isLoading).toBe(false);
  });

  it("erro seguido de sucesso", async () => {
    svc.bank.getSaldoDisponivel
      .mockRejectedValueOnce(new Error("HTTP 500"))
      .mockResolvedValueOnce(bal(5));
    const { result } = renderHook(() => useBankBalance());
    await act(async () => {});
    expect(result.current.error).toBe("HTTP 500");

    await act(async () => {
      await result.current.refetch();
    });
    expect(result.current.error).toBeNull();
    expect(result.current.balance?.saldoDisponivel).toBe(5);
  });

  it("desmontar cancela a consulta e não atualiza estado depois", async () => {
    const slow = deferred<ReturnType<typeof bal>>();
    svc.bank.getSaldoDisponivel.mockReturnValue(slow.promise);
    const { result, unmount } = renderHook(() => useBankBalance());
    const signal = svc.bank.getSaldoDisponivel.mock.calls[0][0] as AbortSignal;

    unmount();
    slow.resolve(bal(7));
    await Promise.resolve();

    expect(signal.aborted).toBe(true);
    expect(result.current.balance).toBeNull();
  });

  it("cancelamento não vira mensagem de erro", async () => {
    svc.bank.getSaldoDisponivel.mockRejectedValue(
      new DOMException("x", "AbortError"),
    );
    const { result } = renderHook(() => useBankBalance());
    await act(async () => {});

    expect(result.current.error).toBeNull();
  });
});

describe("useDashboard", () => {
  const params = (month: number, signal?: AbortSignal) => ({
    startDate: "a",
    endDate: "b",
    month,
    year: 2026,
    signal,
  });

  it("alteração rápida de filtro: a consulta antiga devolve null e só a nova entrega dados", async () => {
    const old = deferred<{ v: string }>();
    svc.dash.getDashboardData
      .mockReturnValueOnce(old.promise)
      .mockResolvedValueOnce({ v: "novo" });
    const { result } = renderHook(() => useDashboard());

    let a!: Promise<unknown>;
    let b!: unknown;
    await act(async () => {
      a = result.current.getDashboardData(params(11));
      b = await result.current.getDashboardData(params(12));
      old.resolve({ v: "VELHO" });
      await a;
    });

    expect(b).toEqual({ v: "novo" });
    expect(await a).toBeNull();
    expect(result.current.isLoading).toBe(false);
  });

  it("o sinal do chamador cancela a consulta: devolve null, sem erro", async () => {
    svc.dash.getDashboardData.mockImplementation(
      ({ signal }: { signal: AbortSignal }) =>
        new Promise((_r, rej) =>
          signal.addEventListener("abort", () => rej(signal.reason)),
        ),
    );
    const { result } = renderHook(() => useDashboard());
    const caller = new AbortController();

    let out: unknown = "pendente";
    await act(async () => {
      const p = result.current.getDashboardData(params(11, caller.signal));
      caller.abort();
      out = await p;
    });

    expect(out).toBeNull();
    expect(result.current.error).toBeNull();
    expect(result.current.isLoading).toBe(false);
  });

  it("falha real: devolve null e expõe a mensagem; depois um sucesso limpa o erro", async () => {
    svc.dash.getDashboardData
      .mockRejectedValueOnce(new Error("HTTP 502"))
      .mockResolvedValueOnce({ v: 1 });
    const { result } = renderHook(() => useDashboard());

    await act(async () => {
      expect(await result.current.getDashboardData(params(11))).toBeNull();
    });
    expect(result.current.error).toBe("HTTP 502");

    await act(async () => {
      expect(await result.current.getDashboardData(params(12))).toEqual({
        v: 1,
      });
    });
    expect(result.current.error).toBeNull();
  });

  it("getDashboardData é estável (seguro em dependências de efeito)", async () => {
    svc.dash.getDashboardData.mockResolvedValue({});
    const { result, rerender } = renderHook(() => useDashboard());
    const fn = result.current.getDashboardData;

    await act(async () => {
      await result.current.getDashboardData(params(1));
    });
    rerender();

    expect(result.current.getDashboardData).toBe(fn);
  });
});

describe("useCieloRecebimentos", () => {
  it("carrega na montagem, com isLoading true até a 1ª resposta", async () => {
    const gate = deferred<{ ok: boolean }>();
    svc.cielo.consultar.mockReturnValue(gate.promise);
    const { result } = renderHook(() => useCieloRecebimentos());
    expect(result.current.isLoading).toBe(true);

    await act(async () => {
      gate.resolve({ ok: true });
      await gate.promise;
    });

    expect(result.current.dados).toEqual({ ok: true });
    expect(result.current.isLoading).toBe(false);
  });

  it("recarregar duplicado: a resposta antiga não sobrescreve a nova", async () => {
    const first = deferred<{ v: number }>();
    svc.cielo.consultar
      .mockReturnValueOnce(first.promise)
      .mockResolvedValueOnce({ v: 2 });
    const { result } = renderHook(() => useCieloRecebimentos());

    await act(async () => {
      await result.current.recarregar();
    });
    await act(async () => {
      first.resolve({ v: 1 });
      await Promise.resolve();
    });

    expect(result.current.dados).toEqual({ v: 2 });
  });

  it("erro seguido de sucesso; timeout mostra a mensagem de tempo", async () => {
    svc.cielo.consultar
      .mockRejectedValueOnce(new ApiTransportError("timeout", "GET"))
      .mockResolvedValueOnce({ v: 3 });
    const { result } = renderHook(() => useCieloRecebimentos());
    await act(async () => {});
    expect(result.current.erro).toMatch(/demorou demais/i);

    await act(async () => {
      await result.current.recarregar();
    });
    expect(result.current.erro).toBeNull();
    expect(result.current.dados).toEqual({ v: 3 });
  });

  it("desmontar cancela a consulta", async () => {
    svc.cielo.consultar.mockReturnValue(new Promise(() => {}));
    const { unmount } = renderHook(() => useCieloRecebimentos());
    const signal = svc.cielo.consultar.mock.calls[0][0] as AbortSignal;

    unmount();

    expect(signal.aborted).toBe(true);
  });
});

describe("useCep", () => {
  it("duas consultas em sequência: a antiga rejeita com AbortError; só a nova entrega o endereço", async () => {
    const first = deferred<{ logradouro: string }>();
    svc.cep.consultarCep
      .mockReturnValueOnce(first.promise)
      .mockResolvedValueOnce({ logradouro: "Rua Nova" });
    const { result } = renderHook(() => useCep());

    let a!: Promise<unknown>;
    let b!: unknown;
    await act(async () => {
      a = result.current.consultarCep("30130010").catch((e) => e);
      b = await result.current.consultarCep("30140000");
      first.resolve({ logradouro: "Rua Velha" });
    });

    expect(b).toEqual({ logradouro: "Rua Nova" });
    expect(isAbortError(await a)).toBe(true);
    expect(result.current.error).toBeNull();
  });

  it("consultarCep é estável e repassa o sinal ao serviço", async () => {
    svc.cep.consultarCep.mockResolvedValue(null);
    const { result, rerender } = renderHook(() => useCep());
    const fn = result.current.consultarCep;

    await act(async () => {
      await result.current.consultarCep("30130010");
    });
    rerender();

    expect(result.current.consultarCep).toBe(fn);
    expect(svc.cep.consultarCep.mock.calls[0][1]).toBeInstanceOf(AbortSignal);
  });
});

describe("useClientForm — closure desatualizada no CEP", () => {
  const cepEvent = (value: string) => ({ target: { value } }) as never;

  it("REGRESSÃO: o blur do CEP não restaura os erros de endereço que a busca acabou de limpar", async () => {
    svc.cep.consultarCep.mockResolvedValue({
      logradouro: "Rua A",
      bairro: "Centro",
      localidade: "Santa Luzia",
      uf: "MG",
    });
    const { result } = renderHook(() => useClientForm({ onSubmit: vi.fn() }));

    // Estado inicial: usuário saiu dos campos de endereço vazios -> erros.
    act(() => {
      result.current.handleFieldBlur("endereco")({
        target: { value: "" },
      } as never);
      result.current.handleFieldBlur("bairro")({
        target: { value: "" },
      } as never);
    });
    const before = result.current.formErrors;
    expect(before.endereco || before.bairro).toBeTruthy();

    await act(async () => {
      await result.current.handleCepBlur(cepEvent("30.130-010"));
    });

    // A busca preencheu o endereço e limpou os erros; o fim do blur não pode trazê-los de volta.
    expect(result.current.formData.endereco).toBe("Rua A");
    expect(result.current.formErrors.endereco).toBe("");
    expect(result.current.formErrors.bairro).toBe("");
  });

  it("CEP substituído durante a busca: o abort é ignorado (sem toast de erro nem preenchimento antigo)", async () => {
    svc.cep.consultarCep.mockRejectedValue(new DOMException("x", "AbortError"));
    const { result } = renderHook(() => useClientForm({ onSubmit: vi.fn() }));
    const { showError } = await import("@/utils/common/toastUtils");

    await act(async () => {
      await result.current.handleCepBlur(cepEvent("30130010"));
    });

    expect(showError).not.toHaveBeenCalled();
    expect(result.current.formData.endereco).toBe("");
  });
});

describe("useBackup", () => {
  const storage = { current: 1, max: 10, raw: "1/10 MB", percentage: 10 };

  it("REGRESSÃO: o fim do backup não apaga o loading da consulta de armazenamento que ele dispara", async () => {
    const storageGate = deferred<typeof storage>();
    svc.backup.startBackup.mockResolvedValue({
      message: "iniciado",
      requiresAuth: false,
    });
    svc.backup.getStorage.mockReturnValue(storageGate.promise);
    const { result } = renderHook(() => useBackup());

    await act(async () => {
      await result.current.runBackup();
    });
    // O backup terminou, mas o armazenamento ainda está sendo consultado: continua carregando.
    expect(result.current.isLoading).toBe(true);

    await act(async () => {
      storageGate.resolve(storage);
      await storageGate.promise;
    });
    expect(result.current.isLoading).toBe(false);
    expect(result.current.storage).toEqual(storage);
  });

  it("backup sem resposta: mensagem de resultado INCERTO (pode ter começado), uma só chamada", async () => {
    svc.backup.startBackup.mockRejectedValue(
      new ApiTransportError("timeout", "POST"),
    );
    const { result } = renderHook(() => useBackup());

    await act(async () => {
      await result.current.runBackup();
    });

    expect(result.current.error).toMatch(/confirmar se a opera/i);
    expect(result.current.error).not.toMatch(/tente novamente/i);
    expect(svc.backup.startBackup).toHaveBeenCalledTimes(1);
    expect(result.current.isLoading).toBe(false);
  });

  it("refreshStorage repetido: a resposta antiga não sobrescreve a nova", async () => {
    const old = deferred<typeof storage>();
    svc.backup.getStorage
      .mockReturnValueOnce(old.promise)
      .mockResolvedValueOnce({ ...storage, percentage: 80 });
    const { result } = renderHook(() => useBackup());

    await act(async () => {
      void result.current.refreshStorage();
      await result.current.refreshStorage();
    });
    await act(async () => {
      old.resolve({ ...storage, percentage: 5 });
      await Promise.resolve();
    });

    expect(result.current.storage?.percentage).toBe(80);
  });

  it("backup que exige autorização expõe a URL e não consulta o armazenamento", async () => {
    svc.backup.startBackup.mockResolvedValue({
      message: "https://auth.example/x",
      requiresAuth: true,
      authUrl: "https://auth.example/x",
    });
    const { result } = renderHook(() => useBackup());

    await act(async () => {
      await result.current.runBackup();
    });

    expect(result.current.authUrl).toBe("https://auth.example/x");
    expect(svc.backup.getStorage).not.toHaveBeenCalled();
  });
});

describe("useTabelaPrecoCliente", () => {
  const t = (id: number, over: object = {}) =>
    ({
      id,
      competenciaMes: 12,
      competenciaAno: 2026,
      itens: [],
      ...over,
    }) as never;

  it("abrir a tabela B enquanto a A ainda carrega: a resposta da A nunca aparece", async () => {
    const a = deferred<unknown>();
    svc.tabela.buscarTabela
      .mockReturnValueOnce(a.promise)
      .mockResolvedValueOnce(t(2));
    const { result } = renderHook(() => useTabelaPrecoCliente());

    await act(async () => {
      void result.current.carregarTabela(1);
      await result.current.carregarTabela(2);
    });
    await act(async () => {
      a.resolve(t(1));
      await Promise.resolve();
    });

    expect(result.current.tabela?.id).toBe(2);
    expect(result.current.isLoading).toBe(false);
  });

  it("REGRESSÃO: confirmar item da tabela A, concluído depois de abrir a B, não sobrescreve a B", async () => {
    svc.tabela.buscarTabela.mockImplementation(async (id: number) => t(id));
    const gate = deferred<unknown>();
    svc.tabela.confirmarItem.mockReturnValue(gate.promise);
    const { result } = renderHook(() => useTabelaPrecoCliente());
    await act(async () => {
      await result.current.carregarTabela(1);
    });

    let pending!: Promise<void>;
    act(() => {
      pending = result.current.confirmarItem(5, "COD");
    });
    await act(async () => {
      await result.current.carregarTabela(2); // o usuário abriu outra tabela
    });
    await act(async () => {
      gate.resolve(t(1, { confirmada: true }));
      await pending;
    });

    expect(svc.tabela.confirmarItem).toHaveBeenCalledWith(1, 5, "COD"); // operou na tabela certa
    expect(result.current.tabela?.id).toBe(2); // a tela continua na B
  });

  it("confirmar em lote: recarrega só se o usuário continua na mesma tabela", async () => {
    svc.tabela.buscarTabela.mockImplementation(async (id: number) => t(id));
    const gate = deferred<number>();
    svc.tabela.confirmarEmLote.mockReturnValue(gate.promise);
    const { result } = renderHook(() => useTabelaPrecoCliente());
    await act(async () => {
      await result.current.carregarTabela(1);
    });

    let pending!: Promise<number>;
    act(() => {
      pending = result.current.confirmarEmLote();
    });
    await act(async () => {
      await result.current.carregarTabela(2);
    });
    const loadsBefore = svc.tabela.buscarTabela.mock.calls.length;
    await act(async () => {
      gate.resolve(3);
      await pending;
    });

    expect(await pending).toBe(3);
    expect(svc.tabela.buscarTabela.mock.calls.length).toBe(loadsBefore); // não puxou de volta para a 1
    expect(result.current.tabela?.id).toBe(2);
  });

  it("as funções são estáveis mesmo quando a tabela muda (sem efeitos reexecutando)", async () => {
    svc.tabela.buscarTabela.mockImplementation(async (id: number) => t(id));
    const { result } = renderHook(() => useTabelaPrecoCliente());
    const before = { ...result.current };

    await act(async () => {
      await result.current.carregarTabela(1);
    });

    for (const key of [
      "carregarTabela",
      "carregarHistorico",
      "confirmarItem",
      "confirmarEmLote",
      "duplicar",
      "exportarCsv",
    ] as const) {
      expect(result.current[key]).toBe(before[key]);
    }
  });

  it("histórico: troca rápida de cliente mostra só o último", async () => {
    const old = deferred<unknown[]>();
    svc.tabela.listarPorCliente
      .mockReturnValueOnce(old.promise)
      .mockResolvedValueOnce([{ id: 9 }]);
    const { result } = renderHook(() => useTabelaPrecoCliente());

    await act(async () => {
      void result.current.carregarHistorico(1);
      await result.current.carregarHistorico(2);
    });
    await act(async () => {
      old.resolve([{ id: 1 }]);
      await Promise.resolve();
    });

    expect(result.current.historico).toEqual([{ id: 9 }]);
  });

  it("loading de importação (escrita) é independente do de consulta", async () => {
    const imp = deferred<{ tabelaPrecoClienteId: number }>();
    svc.tabela.importar.mockReturnValue(imp.promise);
    svc.tabela.buscarTabela.mockImplementation(async (id: number) => t(id));
    const { result } = renderHook(() => useTabelaPrecoCliente());

    let pending!: Promise<unknown>;
    act(() => {
      pending = result.current.importar(1, new File(["x"], "a.csv"));
    });
    expect(result.current.isLoading).toBe(true);
    await act(async () => {
      imp.resolve({ tabelaPrecoClienteId: 7 });
      await pending;
    });

    expect(result.current.tabela?.id).toBe(7);
    expect(result.current.isLoading).toBe(false);
  });
});

describe("hooks com loading por contador (useClient, useFreightConfig, useReport, useUpload)", () => {
  it("useClient: operações simultâneas — o loading só cai quando AMBAS terminam; funções estáveis", async () => {
    const a = deferred<unknown>();
    const b = deferred<unknown>();
    svc.client.getClientById.mockReturnValue(a.promise);
    svc.client.getClientSummary.mockReturnValue(b.promise);
    const { result, rerender } = renderHook(() => useClient());
    const fn = result.current.getClientById;

    let pa!: Promise<unknown>;
    let pb!: Promise<unknown>;
    act(() => {
      pa = result.current.getClientById(1);
      pb = result.current.getClientSummary(1);
    });
    await act(async () => {
      a.resolve({});
      await pa;
    });
    expect(result.current.isLoading).toBe(true);
    await act(async () => {
      b.resolve({});
      await pb;
    });

    expect(result.current.isLoading).toBe(false);
    rerender();
    expect(result.current.getClientById).toBe(fn);
  });

  it("useClient: erro seguido de sucesso", async () => {
    svc.client.getAllClientsForSelection
      .mockRejectedValueOnce(new Error("HTTP 500"))
      .mockResolvedValueOnce([]);
    const { result } = renderHook(() => useClient());

    await act(async () => {
      await result.current.getAllClientsForSelection().catch(() => {});
    });
    expect(result.current.error).toBe("HTTP 500");
    await act(async () => {
      await result.current.getAllClientsForSelection();
    });
    expect(result.current.error).toBeNull();
    expect(result.current.isLoading).toBe(false);
  });

  it("useFreightConfig: atualização (escrita) sem resposta -> mensagem de resultado incerto", async () => {
    svc.freight.updateFreightConfig.mockRejectedValue(
      new ApiTransportError("network", "PUT"),
    );
    const { result } = renderHook(() => useFreightConfig());

    await act(async () => {
      await result.current.updateFreightConfig({}).catch(() => {});
    });

    expect(result.current.error).toMatch(/confirmar se a opera/i);
    expect(svc.freight.updateFreightConfig).toHaveBeenCalledTimes(1);
  });

  it("useReport: duas gerações simultâneas não derrubam o loading uma da outra", async () => {
    const a = deferred<Blob>();
    const b = deferred<Blob>();
    svc.report.fetchMonthlyReport
      .mockReturnValueOnce(a.promise)
      .mockReturnValueOnce(b.promise);
    const { result } = renderHook(() => useReport());

    let pa!: Promise<unknown>;
    let pb!: Promise<unknown>;
    act(() => {
      pa = result.current.generateReport("2026-12-01", "2026-12-31");
      pb = result.current.generateReport("2026-11-01", "2026-11-30");
    });
    await act(async () => {
      a.resolve(new Blob(["x"]));
      await pa;
    });
    expect(result.current.isGenerating).toBe(true);
    await act(async () => {
      b.resolve(new Blob(["y"]));
      await pb;
    });
    expect(result.current.isGenerating).toBe(false);
  });

  it("useReport: intervalo inválido e timeout têm mensagens corretas", async () => {
    const { result } = renderHook(() => useReport());
    await act(async () => {
      await result.current.generateReport("2026-12-01", "2026-12-01");
    });
    expect(result.current.error).toBe("Informe um intervalo de datas válido");

    svc.report.fetchMonthlyReport.mockRejectedValue(
      new ApiTransportError("timeout", "GET"),
    );
    await act(async () => {
      await result.current.generateReport("2026-12-01", "2026-12-31");
    });
    expect(result.current.error).toMatch(/demorou demais/i);
  });

  it("useUpload: upload (escrita) sem resposta -> resultado incerto, nada é reenviado", async () => {
    svc.purchase.uploadPurchases.mockRejectedValue(
      new ApiTransportError("timeout", "POST"),
    );
    const { result } = renderHook(() => useUpload());

    await act(async () => {
      await result.current
        .processFiles([new File(["x"], "a.pdf")])
        .catch(() => {});
    });

    expect(result.current.error).toMatch(/verifique o resultado/i);
    expect(svc.purchase.uploadPurchases).toHaveBeenCalledTimes(1);
    expect(result.current.isLoading).toBe(false);
  });

  it("useUpload: arquivo acima de 10MB é recusado sem chamar o serviço", async () => {
    const { result } = renderHook(() => useUpload());
    const big = new File([new Uint8Array(11 * 1024 * 1024)], "grande.pdf");

    await act(async () => {
      await result.current.processFiles([big]).catch(() => {});
    });

    expect(result.current.error).toMatch(/10MB/);
    expect(svc.purchase.uploadPurchases).not.toHaveBeenCalled();
  });
});
