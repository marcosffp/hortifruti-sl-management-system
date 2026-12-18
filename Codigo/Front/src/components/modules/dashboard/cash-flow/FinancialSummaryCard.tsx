import Card from "@/components/ui/Card";
import type { DashboardData } from "@/services/dashboard/dashboardService";
import { formatCurrency } from "@/utils/common/formatCurrency";

interface FinancialSummaryCardProps {
  dashboardData: DashboardData | null;
}

const UNAVAILABLE = "—";

export default function FinancialSummaryCard({
  dashboardData,
}: FinancialSummaryCardProps) {
  // Sem resposta do backend (`null`) os totais são DESCONHECIDOS, não zero: "R$ 0,00" e "0,00%"
  // seriam lidos como "período sem movimento". Zero só aparece quando o backend o informa.
  const totais = dashboardData?.Totais ?? null;
  const receita = totais ? (totais.TotalReceita ?? 0) : null;
  const custo = totais ? Math.abs(totais.TotalCusto ?? 0) : null;
  const margem = totais ? (totais.MargemLucro ?? 0) : null;
  const saldo = receita !== null && custo !== null ? receita - custo : null;

  return (
    <Card title="Resumo Financeiro">
      <div className="grid grid-cols-1 sm:grid-cols-2 md:grid-cols-4 gap-3 sm:gap-4">
        <div className="bg-green-50 p-4 rounded-lg">
          <p className="text-sm text-gray-600">Total Receita</p>
          <p className="text-2xl font-bold text-green-700">
            {receita === null ? UNAVAILABLE : formatCurrency(receita)}
          </p>
        </div>
        <div className="bg-red-50 p-4 rounded-lg">
          <p className="text-sm text-gray-600">Total Custos</p>
          <p className="text-2xl font-bold text-red-600">
            {custo === null ? UNAVAILABLE : formatCurrency(custo)}
          </p>
        </div>
        <div className="bg-blue-50 p-4 rounded-lg">
          <p className="text-sm text-gray-600">Margem de Lucro</p>
          <p className="text-2xl font-bold text-blue-600">
            {margem === null ? UNAVAILABLE : `${margem.toFixed(2)}%`}
          </p>
        </div>
        <div className="bg-purple-50 p-4 rounded-lg">
          <p className="text-sm text-gray-600">Saldo</p>
          <p
            className={`text-2xl font-bold ${
              saldo !== null && saldo < 0 ? "text-red-600" : "text-purple-600"
            }`}
          >
            {saldo === null ? UNAVAILABLE : formatCurrency(saldo)}
          </p>
        </div>
      </div>
    </Card>
  );
}
