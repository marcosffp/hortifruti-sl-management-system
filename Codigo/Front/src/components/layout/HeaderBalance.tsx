"use client";

import { AlertCircle, Landmark, Loader2 } from "lucide-react";
import { Component, type ReactNode } from "react";
import { useBankBalance } from "@/hooks/finance/useBankBalance";
import { formatWallClockTimeBR } from "@/utils/common/dateUtils";

/**
 * O saldo é um extra do Header: se a renderização dele falhar, some sozinho em vez de derrubar o
 * shell inteiro (menu, cabeçalho) para a tela de erro.
 */
class HeaderBalanceBoundary extends Component<
  { children: ReactNode },
  { failed: boolean }
> {
  state = { failed: false };

  static getDerivedStateFromError() {
    return { failed: true };
  }

  render() {
    return this.state.failed ? null : this.props.children;
  }
}

/** Saldo bancário compacto para o Header. Reaproveita `useBankBalance` (mesma fonte do card do Dashboard); clicar atualiza. */
export default function HeaderBalance() {
  return (
    <HeaderBalanceBoundary>
      <HeaderBalanceContent />
    </HeaderBalanceBoundary>
  );
}

function HeaderBalanceContent() {
  const { balance, isLoading, error, refetch } = useBankBalance();

  const valor = balance
    ? `R$ ${balance.saldoDisponivel.toLocaleString("pt-BR", {
        minimumFractionDigits: 2,
        maximumFractionDigits: 2,
      })}`
    : null;

  const title = error
    ? `${error} — clique para tentar novamente`
    : balance
      ? `Saldo disponível — Banco do Brasil. Atualizado às ${formatWallClockTimeBR(balance.consultadoEm)}. Clique para atualizar.`
      : "Consultando saldo...";

  return (
    <button
      type="button"
      onClick={() => refetch()}
      disabled={isLoading}
      title={title}
      aria-label={
        valor
          ? `Saldo disponível ${valor}. Atualizar`
          : "Saldo disponível. Atualizar"
      }
      className="flex min-h-10 items-center gap-1.5 rounded-md px-2 text-sm font-semibold hover:bg-white/15 disabled:cursor-wait"
    >
      {isLoading ? (
        <Loader2 size={16} className="animate-spin" aria-hidden="true" />
      ) : error ? (
        <AlertCircle size={16} aria-hidden="true" />
      ) : (
        <Landmark size={16} aria-hidden="true" />
      )}
      <span className="whitespace-nowrap">
        {valor ?? (error ? "Saldo indisponível" : "R$ ...")}
      </span>
    </button>
  );
}
