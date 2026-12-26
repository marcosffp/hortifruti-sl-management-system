import type { TipoReferencia } from "@/types/notification/notificacoesTypes";
import {
  currentMonthYearSaoPaulo,
  formatCivilDate,
  getLastDaysInterval,
  parseCivilDateParts,
} from "@/utils/common/dateUtils";

export const MESES_PT_BR = Array.from({ length: 12 }, (_, i) =>
  new Date(2000, i, 1).toLocaleString("pt-BR", { month: "long" }),
);

// "Mês" por padrão sugere o mês anterior ao de hoje (o mês do pedido mais recente já fechado).
export function getMesAnoAnteriorPadrao(): { mes: number; ano: number } {
  const { month, year } = currentMonthYearSaoPaulo();
  if (month === 1) {
    return { mes: 12, ano: year - 1 };
  }
  return { mes: month - 1, ano: year };
}

// "Período" por padrão sugere os últimos 7 dias (incluindo hoje).
export function getPeriodoPadrao(): { dataInicial: string; dataFinal: string } {
  const { start, end } = getLastDaysInterval(7);
  return { dataInicial: start, dataFinal: end };
}

function formatarDiaMes(dataISO: string): string {
  const parts = parseCivilDateParts(dataISO);
  if (!parts) return dataISO;
  const nomeMes = formatCivilDate(dataISO, { month: "long" });
  return `${String(parts[2]).padStart(2, "0")} de ${nomeMes}`;
}

export function gerarTextoReferencia(
  tipo: TipoReferencia,
  mes: number,
  ano: number,
  dataInicial: string,
  dataFinal: string,
): string {
  if (tipo === "mes") {
    return `Encaminhamos as informações referentes ao pedido realizado no mês de ${MESES_PT_BR[mes - 1]} de ${ano}.`;
  }
  return `Encaminhamos as informações referentes ao pedido realizado no período de ${formatarDiaMes(dataInicial)} a ${formatarDiaMes(dataFinal)}.`;
}
