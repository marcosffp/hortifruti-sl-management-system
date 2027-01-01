"use client";

import {
  ArrowDown,
  ArrowLeft,
  ArrowRight,
  ArrowUp,
  Download,
  Edit,
  FileArchive,
  RefreshCw,
  Search,
  Trash2,
  Wallet,
} from "lucide-react";
import { useCallback, useEffect, useState } from "react";
import RoleGuard from "@/components/auth/RoleGuard";
import ConfirmDeleteModal from "@/components/modals/common/ConfirmDeleteModal";
import TransactionEditModal from "@/components/modals/finance/TransactionEditModal";
import StatementResultCard from "@/components/modules/finance/StatementResultCard";
import Button from "@/components/ui/Button";
import GameLoadingOverlay from "@/components/ui/GameLoadingOverlay";
import Loading from "@/components/ui/Loading";
import { useStatementImport } from "@/hooks/finance/useStatementImport";
import { useTransaction } from "@/hooks/finance/useTransaction";
import type {
  TransactionRequest,
  TransactionResponse,
} from "@/services/finance/transactionService";
import { getErrorMessage } from "@/types/common/errorType";
import type { Page } from "@/types/common/PagesType";
import {
  formatCivilDateBR,
  getCurrentMonthIntervalUntilToday,
} from "@/utils/common/dateUtils";
import { isAbortError } from "@/utils/common/httpError";
import { logError } from "@/utils/common/logger";
import {
  showError,
  showInfo,
  showSuccess,
  showWarning,
} from "@/utils/common/toastUtils";

// A API de extratos do BB rejeita datas futuras, então o fim do "mês atual"
// nunca deve passar de hoje (calendário de Brasília; ver dateUtils).
function getCurrentMonthRange() {
  const { start, end } = getCurrentMonthIntervalUntilToday();
  return { startDate: start, endDate: end };
}

// Valor monetário ainda desconhecido (carregando/erro) aparece como "—", nunca como R$ 0,00.
function formatTotal(value: number | null): string {
  if (value === null) return "—";
  return `R$ ${value.toLocaleString("pt-BR", {
    minimumFractionDigits: 2,
    maximumFractionDigits: 2,
  })}`;
}

export default function FinancialLaunchesPage() {
  const {
    isLoading,
    getTotalRevenue,
    getTotalExpenses,
    getTotalBalance,
    getAllTransactions,
    deleteTransaction,
    updateTransaction,
    exportTransactionsAsExcel,
    exportTransactionsComplete,
    getAllCategories,
  } = useTransaction();

  const {
    extratos,
    generateExtratos,
    cancelExtratos,
    verifyExtratos,
    acknowledgeUnknown,
    downloadSicoobPdf,
    downloadSicoobExcel,
    downloadBBPdf,
    downloadBBExcel,
  } = useStatementImport();

  // `null` = desconhecido (consulta ainda não concluída ou falha). Zero só quando o backend disser 0.
  const [totalRevenue, setTotalRevenue] = useState<number | null>(null);
  const [totalExpenses, setTotalExpenses] = useState<number | null>(null);
  const [totalBalance, setTotalBalance] = useState<number | null>(null);
  const [summaryError, setSummaryError] = useState(false);
  const [transactionsError, setTransactionsError] = useState<string | null>(
    null,
  );
  const [transactions, setTransactions] = useState<TransactionResponse[]>([]);
  const [categories, setCategories] = useState<string[]>([
    "Todas as categorias",
  ]);
  const [search, setSearch] = useState("");
  const [type, setType] = useState("Todos os tipos");
  const [category, setCategory] = useState("Todas as categorias");
  const [page, setPage] = useState(0);
  const [totalPages, setTotalPages] = useState(1);
  const [isEditModalOpen, setIsEditModalOpen] = useState(false);
  const [deleteTarget, setDeleteTarget] = useState<number | null>(null);
  const [currentTransaction, setCurrentTransaction] =
    useState<TransactionResponse | null>(null);
  const [exportKind, setExportKind] = useState<"excel" | "complete" | null>(
    null,
  );

  const [startDate, setStartDate] = useState(
    () => getCurrentMonthRange().startDate,
  );

  const [endDate, setEndDate] = useState(() => getCurrentMonthRange().endDate);

  const fetchSummaryData = useCallback(async () => {
    try {
      // Em paralelo: uma nova consulta substitui a anterior por inteiro (ver `useTransaction`).
      const [revenue, expenses, balance] = await Promise.all([
        getTotalRevenue(startDate, endDate),
        getTotalExpenses(startDate, endDate),
        getTotalBalance(startDate, endDate),
      ]);
      // Só aplica quando as três consultas deram certo: nunca mistura períodos nem preenche com 0.
      setTotalRevenue(revenue ?? null);
      setTotalExpenses(expenses ?? null);
      setTotalBalance(balance ?? null);
      setSummaryError(false);
    } catch (err) {
      // Consulta substituída ou tela desmontada: não é falha, e o resultado vigente virá da outra.
      if (isAbortError(err)) return;
      logError("Erro ao buscar dados do resumo: ", err);
      setTotalRevenue(null);
      setTotalExpenses(null);
      setTotalBalance(null);
      setSummaryError(true);
    }
  }, [startDate, endDate, getTotalRevenue, getTotalExpenses, getTotalBalance]);

  const fetchTransactionsData = useCallback(async () => {
    try {
      const [categories, allTransactions]: [
        string[],
        Page<TransactionResponse> | undefined,
      ] = await Promise.all([
        getAllCategories(),
        getAllTransactions(search, type, category, page),
      ]);
      setCategories(categories);

      if (allTransactions) {
        setTransactions(allTransactions.content || []);
        setTotalPages(allTransactions.totalPages || 1);

        if (
          page >= allTransactions.totalPages &&
          allTransactions.totalPages > 0
        ) {
          setPage(Math.max(0, allTransactions.totalPages - 1));
        }
      } else {
        setTransactions([]);
        setTotalPages(1);
      }
      setTransactionsError(null);
    } catch (err) {
      if (isAbortError(err)) return;
      logError("Erro ao buscar transações: ", err);
      setTransactions([]);
      setTotalPages(1);
      // Falha de consulta não pode aparecer como "Nenhum lançamento encontrado".
      setTransactionsError(getErrorMessage(err));
    }
  }, [search, type, category, page, getAllCategories, getAllTransactions]);

  useEffect(() => {
    fetchSummaryData();
  }, [fetchSummaryData]);

  useEffect(() => {
    const timeoutId = setTimeout(() => {
      fetchTransactionsData();
    }, 300);

    return () => clearTimeout(timeoutId);
  }, [fetchTransactionsData]);

  const handleDelete = (id: number) => {
    setDeleteTarget(id);
  };

  const confirmDeleteTransaction = async () => {
    if (deleteTarget === null) return;
    const id = deleteTarget;
    setDeleteTarget(null);
    try {
      await deleteTransaction(id);
      showSuccess("Lançamento excluído com sucesso!");
      // Totais E tabela: sem recarregar a lista, a linha excluída continuaria na tela.
      fetchSummaryData();
      fetchTransactionsData();
    } catch (err) {
      showError(`Erro ao excluir lançamento: ${getErrorMessage(err)}`);
    }
  };

  const handleEdit = (transaction: TransactionResponse) => {
    setCurrentTransaction(transaction);
    setIsEditModalOpen(true);
  };

  const handleUpdateTransaction = async (formData: TransactionRequest) => {
    if (!currentTransaction) return;

    try {
      await updateTransaction(currentTransaction.id, formData);
      showSuccess("Lançamento atualizado com sucesso!");
      setIsEditModalOpen(false);
      // Totais E tabela: sem recarregar a lista, a linha editada continuaria com os valores antigos.
      fetchSummaryData();
      fetchTransactionsData();
    } catch (err) {
      logError("Erro detalhado:", err);
      showError(`Erro ao atualizar lançamento: ${getErrorMessage(err)}`);
    }
  };

  const handleExport = async () => {
    setExportKind("excel");
    try {
      await exportTransactionsAsExcel(startDate, endDate);
      showSuccess("Exportação Excel realizada com sucesso!");
    } catch (err) {
      showError(`Erro ao exportar lançamentos: ${getErrorMessage(err)}`);
    } finally {
      setExportKind(null);
    }
  };

  const handleExportComplete = async () => {
    setExportKind("complete");
    try {
      await exportTransactionsComplete(startDate, endDate);
      showSuccess("Exportação completa realizada com sucesso!");
    } catch (err) {
      showError(`Erro ao exportar relatório completo: ${getErrorMessage(err)}`);
    } finally {
      setExportKind(null);
    }
  };

  const [startYearStr, startMonthStr] = startDate.split("-");
  const [endYearStr, endMonthStr] = endDate.split("-");
  const isSameMonth =
    startYearStr === endYearStr && startMonthStr === endMonthStr;

  const notifyBank = (
    bank: string,
    result: { status: string; message: string },
  ) => {
    const text = `${bank}: ${result.message}`;
    switch (result.status) {
      case "error":
        return showError(text);
      case "unknown":
        // Pode ter sido gravado: aviso, nunca "erro" nem "sucesso".
        return showWarning(text);
      case "alreadyProcessed":
      case "cancelled":
        return showInfo(text);
      default:
        return showSuccess(text);
    }
  };

  const [verifyingExtratos, setVerifyingExtratos] = useState(false);

  const handleVerifyExtratos = async () => {
    setVerifyingExtratos(true);
    try {
      const outcome = await verifyExtratos();
      if (!outcome) return;
      if (outcome.stillUnknown) {
        showWarning(
          "A importação continua sem confirmação. Verifique com o banco antes de gerar novamente.",
        );
      } else {
        showSuccess("Estado da importação confirmado.");
        fetchSummaryData();
        fetchTransactionsData();
      }
    } catch (err) {
      showWarning(
        `Não foi possível consultar o estado da importação agora: ${getErrorMessage(err)}. O resultado continua sem confirmação.`,
      );
    } finally {
      setVerifyingExtratos(false);
    }
  };

  const handleCancelExtratos = async () => {
    const outcome = await cancelExtratos();
    if (outcome.confirmed) {
      showInfo(
        "Cancelamento confirmado: o que ainda não tinha começado não será importado. Uma importação já iniciada não é desfeita.",
      );
    } else if (outcome.error) {
      showWarning(
        `O banco seguinte não será iniciado, mas o servidor não confirmou o cancelamento: ${getErrorMessage(outcome.error)}`,
      );
    }
  };

  const handleGenerateExtratos = async () => {
    if (!isSameMonth || extratos.isGenerating) return;

    const outcome = await generateExtratos(startDate, endDate);
    if (!outcome) {
      // Há importação sem confirmação: nunca repetir às cegas. Verifica o estado real primeiro.
      if (extratos.hasUnknown) {
        showWarning(
          "Existe uma importação sem confirmação. Verificando o estado antes de gerar novamente…",
        );
        await handleVerifyExtratos();
      }
      return;
    }
    const { sicoobResult, bbResult, anySucceeded } = outcome;

    notifyBank("Sicoob", sicoobResult);
    notifyBank("BB", bbResult);

    if (anySucceeded) {
      fetchSummaryData();
      fetchTransactionsData();
    }
  };

  const handleDownloadSicoobPdf = async () => {
    try {
      await downloadSicoobPdf();
    } catch (err) {
      showError(`Erro ao baixar PDF do Sicoob: ${getErrorMessage(err)}`);
    }
  };

  const handleDownloadSicoobExcel = async () => {
    try {
      await downloadSicoobExcel();
    } catch (err) {
      showError(`Erro ao baixar Excel do Sicoob: ${getErrorMessage(err)}`);
    }
  };

  const handleDownloadBBPdf = async () => {
    try {
      await downloadBBPdf();
    } catch (err) {
      showError(`Erro ao baixar PDF do BB: ${getErrorMessage(err)}`);
    }
  };

  const handleDownloadBBExcel = async () => {
    try {
      await downloadBBExcel();
    } catch (err) {
      showError(`Erro ao baixar Excel do BB: ${getErrorMessage(err)}`);
    }
  };

  return (
    <RoleGuard roles="MANAGER">
      <div className="page-container flex flex-col">
        <div className="mb-8">
          <h1 className="page-title">Lançamentos Financeiros</h1>
          <p className="text-gray-600">
            Gerencie todos os lançamentos financeiros do sistema
          </p>
        </div>

        <div className="flex flex-wrap gap-6 mb-8 h-fit">
          <div className="bg-white rounded-lg shadow-sm p-4 min-h-full w-full">
            <h2 className="text-lg font-medium text-gray-800 mb-3">
              Filtro de Período (Resumo e Exportação)
            </h2>
            <div className="flex flex-wrap items-end gap-4">
              <div>
                <label
                  htmlFor="lancamentos-data-inicial"
                  className="block text-sm font-medium text-gray-700 mb-1"
                >
                  Data Inicial
                </label>
                <input
                  id="lancamentos-data-inicial"
                  type="date"
                  value={startDate}
                  onChange={(e) => setStartDate(e.target.value)}
                  className="px-3 py-2 border border-gray-300 rounded-lg focus:outline-none focus:ring-2 focus:ring-green-500"
                />
              </div>
              <div>
                <label
                  htmlFor="lancamentos-data-final"
                  className="block text-sm font-medium text-gray-700 mb-1"
                >
                  Data Final
                </label>
                <input
                  id="lancamentos-data-final"
                  type="date"
                  value={endDate}
                  onChange={(e) => setEndDate(e.target.value)}
                  className="px-3 py-2 border border-gray-300 rounded-lg focus:outline-none focus:ring-2 focus:ring-green-500"
                />
              </div>
              <button
                type="button"
                onClick={() => {
                  const range = getCurrentMonthRange();
                  setStartDate(range.startDate);
                  setEndDate(range.endDate);
                }}
                className="px-4 py-2 bg-[var(--primary)] text-white rounded-lg hover:bg-[var(--primary-dark)] cursor-pointer transition-colors"
              >
                Mês Atual
              </button>
              <Button
                variant="outline"
                onClick={handleGenerateExtratos}
                disabled={!isSameMonth || extratos.isGenerating}
                title={
                  !isSameMonth
                    ? "Selecione um período dentro de um único mês"
                    : undefined
                }
                className="border border-gray-300 text-gray-700 px-4 py-2"
                icon={
                  extratos.isGenerating ? undefined : <RefreshCw size={18} />
                }
              >
                {extratos.isGenerating ? "Gerando..." : "Gerar Extratos"}
              </Button>
            </div>
            {!isSameMonth && (
              <p className="text-xs text-amber-600 mt-2">
                A busca de extratos via API só funciona dentro de um único mês.
              </p>
            )}

            {extratos.hasUnknown && (
              <section
                aria-label="Importação sem confirmação"
                className="mt-4 rounded-lg border border-amber-300 bg-amber-50 p-4"
              >
                <p
                  role="status"
                  aria-live="polite"
                  className="text-sm font-medium text-amber-900"
                >
                  Não foi possível confirmar a importação. Ela pode ter sido
                  concluída: verifique o estado antes de gerar os extratos
                  novamente.
                </p>
                <div className="mt-3 flex flex-wrap gap-3">
                  <button
                    type="button"
                    onClick={handleVerifyExtratos}
                    disabled={verifyingExtratos}
                    className="rounded-md bg-amber-600 px-3 py-1.5 text-sm font-medium text-white hover:bg-amber-700 disabled:cursor-not-allowed disabled:opacity-60"
                  >
                    {verifyingExtratos ? "Verificando…" : "Verificar status"}
                  </button>
                  <button
                    type="button"
                    onClick={acknowledgeUnknown}
                    disabled={verifyingExtratos}
                    className="rounded-md border border-amber-400 bg-white px-3 py-1.5 text-sm font-medium text-amber-900 hover:bg-amber-100 disabled:opacity-60"
                  >
                    Já verifiquei, permitir nova importação
                  </button>
                </div>
              </section>
            )}

            {(extratos.sicoobResult || extratos.bbResult) && (
              <div className="mt-4 grid grid-cols-1 md:grid-cols-2 gap-4">
                {extratos.sicoobResult && (
                  <StatementResultCard
                    title="Sicoob"
                    status={extratos.sicoobResult.status}
                    message={extratos.sicoobResult.message}
                    onDownloadPdf={handleDownloadSicoobPdf}
                    onDownloadExcel={handleDownloadSicoobExcel}
                  />
                )}
                {extratos.bbResult && (
                  <StatementResultCard
                    title="Banco do Brasil"
                    status={extratos.bbResult.status}
                    message={extratos.bbResult.message}
                    onDownloadPdf={handleDownloadBBPdf}
                    onDownloadExcel={handleDownloadBBExcel}
                  />
                )}
              </div>
            )}
          </div>
        </div>

        <div className="grid grid-cols-1 md:grid-cols-3 gap-6 mb-8">
          <div className="bg-white rounded-lg shadow-sm p-6 flex items-center justify-between">
            <div>
              <p className="text-sm text-gray-500">Total de Entradas</p>
              {isLoading ? (
                <h2 className="text-2xl font-bold text-green-700">
                  <Loading />
                </h2>
              ) : summaryError ? (
                <h2 className="text-2xl font-bold text-red-600">Erro</h2>
              ) : (
                <h2 className="text-2xl font-bold text-green-700">
                  {formatTotal(totalRevenue)}
                </h2>
              )}
              <p className="text-xs text-gray-500">
                Período: {formatCivilDateBR(startDate)} a{" "}
                {formatCivilDateBR(endDate)}
              </p>
            </div>
            <ArrowUp className="text-green-500" size={24} />
          </div>

          <div className="bg-white rounded-lg shadow-sm p-6 flex items-center justify-between">
            <div>
              <p className="text-sm text-gray-500">Total de Saídas</p>
              {isLoading ? (
                <h2 className="text-2xl font-bold text-red-600">
                  <Loading />
                </h2>
              ) : summaryError ? (
                <h2 className="text-2xl font-bold text-red-600">Erro</h2>
              ) : (
                <h2 className="text-2xl font-bold text-red-600">
                  {formatTotal(totalExpenses)}
                </h2>
              )}
              <p className="text-xs text-gray-500">
                Período: {formatCivilDateBR(startDate)} a{" "}
                {formatCivilDateBR(endDate)}
              </p>
            </div>
            <ArrowDown className="text-red-500" size={24} />
          </div>

          <div className="bg-white rounded-lg shadow-sm p-6 flex items-center justify-between">
            <div>
              <p className="text-sm text-gray-500">Saldo Total</p>
              {isLoading ? (
                <h2 className="text-2xl font-bold text-gray-800">
                  <Loading />
                </h2>
              ) : summaryError ? (
                <h2 className="text-2xl font-bold text-red-600">Erro</h2>
              ) : (
                <h2 className="text-2xl font-bold text-gray-800">
                  {formatTotal(totalBalance)}
                </h2>
              )}
              <p className="text-xs text-gray-500">
                Período: {formatCivilDateBR(startDate)} a{" "}
                {formatCivilDateBR(endDate)}
              </p>
            </div>
            <Wallet className="text-gray-500" size={24} />
          </div>
        </div>

        <div className="bg-white rounded-lg shadow-sm p-6 flex-grow flex flex-col">
          <div className="flex justify-between flex-wrap space-y-3 items-center mb-6">
            <div>
              <h2 className="text-xl font-semibold text-gray-800">
                Lista de Lançamentos
              </h2>
              <p className="text-sm text-gray-500">
                {transactions?.length || 0} lançamento(s) encontrado(s)
              </p>
            </div>
            <div className="flex gap-4 flex-wrap-reverse">
              <Button
                variant="outline"
                onClick={handleExport}
                disabled={exportKind !== null}
                className="border border-gray-300 text-gray-700 px-4 py-2"
                icon={
                  exportKind === "excel" ? undefined : <Download size={18} />
                }
              >
                {exportKind === "excel" ? "Exportando..." : "Exportar Excel"}
              </Button>
              <Button
                variant="outline"
                onClick={handleExportComplete}
                disabled={exportKind !== null}
                className="border border-green-300 text-green-700 px-4 py-2 hover:bg-green-50"
                icon={
                  exportKind === "complete" ? undefined : (
                    <FileArchive size={18} />
                  )
                }
              >
                {exportKind === "complete"
                  ? "Exportando..."
                  : "Exportar Completo"}
              </Button>
            </div>
          </div>

          <div className="flex items-center gap-4 flex-wrap mb-6">
            <div className="relative flex-grow">
              <Search
                size={18}
                className="absolute left-3 top-1/2 -translate-y-1/2 text-gray-500"
              />
              <input
                type="text"
                placeholder="Buscar por histórico ou categoria..."
                value={search}
                onChange={(e) => setSearch(e.target.value)}
                className="w-full pl-10 pr-4 py-2 border border-gray-300 rounded-lg focus:outline-none focus:ring-2 focus:ring-green-500"
              />
            </div>
            <select
              aria-label="Filtrar por tipo"
              value={type}
              onChange={(e) => setType(e.target.value)}
              className="border border-gray-300 rounded-lg px-4 py-2 focus:outline-none focus:ring-2 focus:ring-green-500"
            >
              <option>Todos os tipos</option>
              <option>Entrada</option>
              <option>Saída</option>
            </select>
            <select
              aria-label="Filtrar por categoria"
              value={category}
              onChange={(e) => setCategory(e.target.value)}
              className="border border-gray-300 rounded-lg px-4 py-2 focus:outline-none focus:ring-2 focus:ring-green-500"
            >
              <option>Todas as categorias</option>
              {categories.map((cat) => (
                <option key={cat} value={cat}>
                  {cat}
                </option>
              ))}
            </select>
          </div>

          <div>
            {isLoading ? (
              <Loading />
            ) : transactionsError ? (
              <p role="alert">
                Erro ao carregar lançamentos: {transactionsError}
              </p>
            ) : transactions && transactions.length > 0 ? (
              <>
                <div className="hidden md:block overflow-x-auto">
                  <table className="min-w-full bg-white">
                    <thead>
                      <tr className="text-left text-gray-600 border-b border-gray-200">
                        <th className="py-3 px-4 font-semibold">Data</th>
                        <th className="py-3 px-4 font-semibold">Histórico</th>
                        <th className="py-3 px-4 font-semibold">Categoria</th>
                        <th className="py-3 px-4 font-semibold">Tipo</th>
                        <th className="py-3 px-4 font-semibold">Valor</th>
                        <th className="py-3 px-4 font-semibold">Banco</th>
                        <th className="py-3 px-4 font-semibold">Ações</th>
                      </tr>
                    </thead>
                    <tbody>
                      {transactions.map((transaction) => (
                        <tr
                          key={transaction.id}
                          className="border-b border-gray-100"
                        >
                          <td className="py-3 px-4">
                            {formatCivilDateBR(transaction.transactionDate)}
                          </td>
                          <td className="py-3 px-4">
                            {transaction.history.slice(0, 30)}...
                          </td>
                          <td className="py-3 px-4">
                            <span className="border border-[var(--neutral-300)] text-xs font-medium px-2.5 py-0.5 rounded-full ">
                              {transaction.category}
                            </span>
                          </td>
                          <td className="py-3 px-4">
                            <span
                              className={`text-xs font-medium px-2.5 py-0.5 rounded-full ${
                                transaction.transactionType === "CREDITO"
                                  ? "bg-green-100 text-green-800"
                                  : "bg-red-100 text-red-800"
                              }`}
                            >
                              {transaction.transactionType === "CREDITO"
                                ? "Entrada"
                                : "Saída"}
                            </span>
                          </td>
                          <td
                            className={`py-3 px-4 ${
                              transaction.transactionType === "CREDITO"
                                ? "text-green-700"
                                : "text-red-600"
                            }`}
                          >
                            {`${
                              transaction.transactionType === "CREDITO"
                                ? "+"
                                : "-"
                            }R$ ${(transaction.amount || 0)
                              .toFixed(2)
                              .replace(".", ",")}`}
                          </td>
                          <td className="py-3 px-4">{transaction.bank}</td>
                          <td className="py-3 px-4 flex space-x-2">
                            <button
                              type="button"
                              className="text-gray-700 hover:text-gray-900"
                              onClick={() => handleEdit(transaction)}
                            >
                              <Edit size={18} />
                            </button>
                            <button
                              type="button"
                              className="text-red-500 hover:text-red-700"
                              onClick={() => handleDelete(transaction.id)}
                              disabled={isLoading}
                            >
                              <Trash2 size={18} />
                            </button>
                          </td>
                        </tr>
                      ))}
                    </tbody>
                  </table>
                </div>

                <div className="md:hidden space-y-3">
                  {transactions.map((transaction) => {
                    const isCredit = transaction.transactionType === "CREDITO";

                    return (
                      <div
                        key={transaction.id}
                        className="border border-gray-200 rounded-lg p-4"
                      >
                        <div className="flex items-start justify-between gap-2">
                          <div className="min-w-0">
                            <p className="font-medium text-gray-800 break-words">
                              {transaction.history}
                            </p>
                            <p className="text-xs text-gray-500 mt-0.5">
                              {formatCivilDateBR(transaction.transactionDate)} ·{" "}
                              {transaction.bank}
                            </p>
                          </div>
                          <p
                            className={`shrink-0 font-semibold ${
                              isCredit ? "text-green-700" : "text-red-600"
                            }`}
                          >
                            {`${isCredit ? "+" : "-"}R$ ${(
                              transaction.amount || 0
                            )
                              .toFixed(2)
                              .replace(".", ",")}`}
                          </p>
                        </div>

                        <div className="flex items-center justify-between mt-3 pt-3 border-t border-gray-100">
                          <div className="flex items-center gap-2">
                            <span className="border border-[var(--neutral-300)] text-xs font-medium px-2.5 py-0.5 rounded-full">
                              {transaction.category}
                            </span>
                            <span
                              className={`text-xs font-medium px-2.5 py-0.5 rounded-full ${
                                isCredit
                                  ? "bg-green-100 text-green-800"
                                  : "bg-red-100 text-red-800"
                              }`}
                            >
                              {isCredit ? "Entrada" : "Saída"}
                            </span>
                          </div>
                          <div className="flex items-center gap-3">
                            <button
                              type="button"
                              className="text-gray-700 hover:text-gray-900"
                              onClick={() => handleEdit(transaction)}
                              aria-label="Editar lançamento"
                            >
                              <Edit size={18} />
                            </button>
                            <button
                              type="button"
                              className="text-red-500 hover:text-red-700"
                              onClick={() => handleDelete(transaction.id)}
                              disabled={isLoading}
                              aria-label="Excluir lançamento"
                            >
                              <Trash2 size={18} />
                            </button>
                          </div>
                        </div>
                      </div>
                    );
                  })}
                </div>
              </>
            ) : (
              <p>Nenhum lançamento encontrado.</p>
            )}
          </div>
          <div className="mt-4 flex flex-wrap items-center justify-start max-sm:justify-center gap-3 sm:gap-5">
            <button
              type="button"
              disabled={page === 0 || isLoading}
              onClick={() => {
                if (page > 0) {
                  setPage(page - 1);
                }
              }}
              className={`flex items-center gap-2 px-3 py-2 rounded-lg border ${
                page === 0 || isLoading
                  ? "bg-gray-200 border-gray-300 cursor-not-allowed"
                  : "bg-white border-gray-300 hover:bg-gray-100 cursor-pointer"
              } transition`}
            >
              <span
                className={`flex items-center justify-center w-8 h-8 rounded-full ${
                  page === 0 || isLoading
                    ? "bg-gray-300"
                    : "bg-gray-100 hover:bg-gray-200"
                }`}
              >
                <ArrowLeft
                  size={20}
                  className={
                    page === 0 || isLoading ? "text-gray-500" : "text-gray-700"
                  }
                />
              </span>
              Anterior
            </button>

            <div className="flex items-center px-4 py-2 bg-gray-100 rounded-lg">
              <span className="text-sm text-gray-600">
                Página {page + 1} de {Math.max(1, totalPages)}
                {transactions?.length > 0 &&
                  ` (${transactions.length} resultados)`}
              </span>
            </div>

            <button
              type="button"
              disabled={page >= totalPages - 1 || totalPages <= 1 || isLoading}
              onClick={() => {
                if (page < totalPages - 1) {
                  setPage(page + 1);
                }
              }}
              className={`flex items-center gap-2 px-3 py-2 rounded-lg border ${
                page >= totalPages - 1 || totalPages <= 1 || isLoading
                  ? "bg-gray-200 border-gray-300 cursor-not-allowed"
                  : "bg-white border-gray-300 hover:bg-gray-100 cursor-pointer"
              } transition`}
            >
              Próxima
              <span
                className={`flex items-center justify-center w-8 h-8 rounded-full ${
                  page >= totalPages - 1 || totalPages <= 1 || isLoading
                    ? "bg-gray-300"
                    : "bg-gray-100 hover:bg-gray-200"
                }`}
              >
                <ArrowRight
                  size={20}
                  className={
                    page >= totalPages - 1 || totalPages <= 1 || isLoading
                      ? "text-gray-500"
                      : "text-gray-700"
                  }
                />
              </span>
            </button>
          </div>
        </div>

        {isEditModalOpen && currentTransaction && (
          <TransactionEditModal
            transaction={currentTransaction}
            categories={categories}
            onClose={() => setIsEditModalOpen(false)}
            onSubmit={handleUpdateTransaction}
          />
        )}

        <GameLoadingOverlay
          isOpen={extratos.isGenerating}
          title="Gerando extratos"
          messages={[
            "Conectando ao Sicoob e Banco do Brasil...",
            "Baixando movimentações do período...",
            "Conferindo lançamentos duplicados...",
            "Quase lá...",
          ]}
          statusText={
            extratos.cancelRequested
              ? "Cancelando… aguardando a importação em andamento terminar"
              : `Importando ${extratos.currentBank === "bb" ? "Banco do Brasil" : "Sicoob"} — ${extratos.step} de ${extratos.totalSteps}`
          }
          action={{
            label: extratos.cancelRequested
              ? "Cancelando…"
              : "Cancelar importação",
            onClick: handleCancelExtratos,
            disabled: extratos.cancelRequested,
            hint: "Uma importação já iniciada não pode ser desfeita.",
          }}
        />

        <GameLoadingOverlay
          isOpen={exportKind !== null}
          title={
            exportKind === "complete"
              ? "Gerando relatório completo"
              : "Exportando lançamentos"
          }
          messages={
            exportKind === "complete"
              ? [
                  "Reunindo extratos e lançamentos...",
                  "Montando planilhas e PDFs...",
                  "Compactando o pacote final...",
                  "Quase lá...",
                ]
              : [
                  "Filtrando lançamentos do período...",
                  "Montando a planilha Excel...",
                  "Quase lá...",
                ]
          }
        />

        <ConfirmDeleteModal
          open={deleteTarget !== null}
          onClose={() => setDeleteTarget(null)}
          onConfirm={confirmDeleteTransaction}
          title="Tem certeza que deseja excluir este lançamento?"
        />
      </div>
    </RoleGuard>
  );
}
