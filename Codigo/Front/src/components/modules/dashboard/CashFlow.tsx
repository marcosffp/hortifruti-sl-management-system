"use client";

import {
  ArcElement,
  BarElement,
  CategoryScale,
  Chart as ChartJS,
  Legend,
  LinearScale,
  LineElement,
  PointElement,
  Title,
  Tooltip,
} from "chart.js";
import { useCallback, useEffect, useState } from "react";
import CashFlowFilters from "@/components/modules/dashboard/cash-flow/CashFlowFilters";
import CashFlowLineChart from "@/components/modules/dashboard/cash-flow/CashFlowLineChart";
import CategoryDistributionChart from "@/components/modules/dashboard/cash-flow/CategoryDistributionChart";
import CategoryRankingList from "@/components/modules/dashboard/cash-flow/CategoryRankingList";
import FinancialSummaryCard from "@/components/modules/dashboard/cash-flow/FinancialSummaryCard";
import RevenueByTypeChart from "@/components/modules/dashboard/cash-flow/RevenueByTypeChart";
import SalesFlowChart from "@/components/modules/dashboard/cash-flow/SalesFlowChart";
import TopProductsByQuantityChart from "@/components/modules/dashboard/cash-flow/TopProductsByQuantityChart";
import TopProductsList from "@/components/modules/dashboard/cash-flow/TopProductsList";
import Loading from "@/components/ui/Loading";
import { useDashboard } from "@/hooks/dashboard/useDashboard";
import type { DashboardData } from "@/services/dashboard/dashboardService";
import { currentMonthYearSaoPaulo } from "@/utils/common/dateUtils";

ChartJS.register(
  CategoryScale,
  LinearScale,
  PointElement,
  LineElement,
  BarElement,
  Title,
  Tooltip,
  Legend,
  ArcElement,
);

type CashFlowProps = {
  startDate: string;
  endDate: string;
  setStartDate: React.Dispatch<React.SetStateAction<string>>;
  setEndDate: React.Dispatch<React.SetStateAction<string>>;
};

export default function CashFlow({
  startDate,
  endDate,
  setStartDate,
  setEndDate,
}: CashFlowProps) {
  const { isLoading, error, getDashboardData } = useDashboard();
  const [dashboardData, setDashboardData] = useState<DashboardData | null>(
    null,
  );

  const [selectedMonth, setSelectedMonth] = useState(
    () => currentMonthYearSaoPaulo().month,
  );
  const [selectedYear, setSelectedYear] = useState(
    () => currentMonthYearSaoPaulo().year,
  );

  // Rascunho dos filtros: só é aplicado (e dispara a busca) quando o usuário clica em "Aplicar Filtro",
  // evitando buscas parciais enquanto o usuário ainda está trocando mês/ano/datas
  const [draftMonth, setDraftMonth] = useState(selectedMonth);
  const [draftYear, setDraftYear] = useState(selectedYear);
  const [draftStartDate, setDraftStartDate] = useState(startDate);
  const [draftEndDate, setDraftEndDate] = useState(endDate);

  const hasPendingChanges =
    draftMonth !== selectedMonth ||
    draftYear !== selectedYear ||
    draftStartDate !== startDate ||
    draftEndDate !== endDate;

  const fetchDashboardData = useCallback(
    async (signal?: AbortSignal) => {
      const data = await getDashboardData({
        startDate,
        endDate,
        month: selectedMonth,
        year: selectedYear,
        signal,
      });
      if (data) {
        setDashboardData(data);
      }
    },
    [getDashboardData, startDate, endDate, selectedMonth, selectedYear],
  );

  useEffect(() => {
    // Cancela a requisição se o usuário navegar para outra tela (ou trocar o
    // filtro) antes dela terminar, liberando a conexão em vez de deixá-la
    // disputando espaço com a navegação.
    const controller = new AbortController();
    fetchDashboardData(controller.signal);
    return () => controller.abort();
  }, [fetchDashboardData]);

  const applyFilters = () => {
    setSelectedMonth(draftMonth);
    setSelectedYear(draftYear);
    setStartDate(draftStartDate);
    setEndDate(draftEndDate);
  };

  // Antes da primeira resposta (o efeito de busca ainda não rodou ou foi cancelado) não há dado
  // nenhum: mostrar o resumo agora exibiria R$ 0,00 como se fosse o resultado do período.
  if (isLoading || (!dashboardData && !error)) {
    return <Loading />;
  }

  if (error) {
    return (
      <div className="bg-red-50 border border-red-200 rounded-lg p-4">
        <p className="text-red-700">Erro ao carregar dados: {error}</p>
      </div>
    );
  }

  return (
    <div className="grid gap-4 sm:gap-6 w-full max-w-full overflow-x-hidden">
      <CashFlowFilters
        draftMonth={draftMonth}
        draftYear={draftYear}
        draftStartDate={draftStartDate}
        draftEndDate={draftEndDate}
        setDraftMonth={setDraftMonth}
        setDraftYear={setDraftYear}
        setDraftStartDate={setDraftStartDate}
        setDraftEndDate={setDraftEndDate}
        hasPendingChanges={hasPendingChanges}
        isLoading={isLoading}
        onApplyFilters={applyFilters}
      />

      <FinancialSummaryCard dashboardData={dashboardData} />

      <div className="grid grid-cols-1 lg:grid-cols-2 gap-4 sm:gap-6">
        <CashFlowLineChart dashboardData={dashboardData} />
        <RevenueByTypeChart dashboardData={dashboardData} />
      </div>

      <div className="grid grid-cols-1 lg:grid-cols-2 gap-4 sm:gap-6">
        <CategoryDistributionChart dashboardData={dashboardData} />
        <CategoryRankingList dashboardData={dashboardData} />
      </div>

      <div className="grid grid-cols-1 lg:grid-cols-2 gap-4 sm:gap-6">
        <SalesFlowChart dashboardData={dashboardData} />
        <TopProductsList dashboardData={dashboardData} />
      </div>

      <TopProductsByQuantityChart dashboardData={dashboardData} />
    </div>
  );
}
