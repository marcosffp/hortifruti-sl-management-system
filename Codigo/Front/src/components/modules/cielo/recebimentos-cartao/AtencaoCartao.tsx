import { AlertTriangle } from "lucide-react";
import type { CieloRecebimentos } from "@/types/cielo/cieloType";
import {
  centavosParaReais,
  centavosSemSimbolo,
  diaMes,
} from "@/utils/cielo/cieloFormat";
import CartaoBase from "./CartaoBase";

type Atencao = NonNullable<CieloRecebimentos["atencao"]>;

export default function AtencaoCartao({ atencao }: { atencao: Atencao }) {
  const semNovaVenda = atencao.recusadasSemNovaVenda;
  const totalSemNovaVenda = semNovaVenda.reduce((s, r) => s + r.valorCent, 0);

  return (
    <CartaoBase
      destaque="atencao"
      titulo={
        <>
          <AlertTriangle
            className="w-5 h-5 text-yellow-600"
            aria-hidden="true"
          />
          Precisa de atenção
        </>
      }
    >
      <div className="space-y-6">
        {semNovaVenda.length > 0 && (
          <div>
            <div className="flex flex-wrap items-baseline justify-between gap-2">
              <h3 className="font-medium text-gray-800">
                {semNovaVenda.length}{" "}
                {semNovaVenda.length === 1
                  ? "venda recusada que ninguém refez"
                  : "vendas recusadas que ninguém refez"}
              </h3>
              <span className="font-semibold text-gray-800">
                {centavosParaReais(totalSemNovaVenda)}
              </span>
            </div>
            <ul className="mt-2 space-y-1 text-sm text-gray-700">
              {semNovaVenda.map((r) => (
                <li key={r.vendaId}>
                  {diaMes(r.data)} às {r.hora}, {centavosParaReais(r.valorCent)}{" "}
                  · {r.formaRotulo}
                  {r.bandeira ? ` · ${r.bandeira}` : ""} · NSU {r.nsu}
                  {r.motivo ? ` · ${r.motivo}` : ""}
                </li>
              ))}
            </ul>
          </div>
        )}

        <div>
          <h3 className="font-medium text-gray-800">
            Cancelamentos de vendas já pagas
            {atencao.cancelamentos.length === 0 ? ": nenhum" : ""}
          </h3>
          {atencao.cancelamentos.length > 0 && (
            <>
              <div className="overflow-x-auto mt-2">
                <table className="w-full text-sm">
                  <thead>
                    <tr className="text-left text-gray-500">
                      <th scope="col" className="px-2 py-2 font-medium">
                        Venda
                      </th>
                      <th scope="col" className="px-2 py-2 font-medium">
                        Cancelado em
                      </th>
                      <th scope="col" className="px-2 py-2 font-medium">
                        Forma
                      </th>
                      <th
                        scope="col"
                        className="px-2 py-2 font-medium text-right"
                      >
                        Valor
                      </th>
                      <th scope="col" className="px-2 py-2 font-medium">
                        Refeita depois?
                      </th>
                      <th scope="col" className="px-2 py-2 font-medium">
                        Sai da previsão de
                      </th>
                    </tr>
                  </thead>
                  <tbody>
                    {atencao.cancelamentos.map((c) => (
                      <tr
                        key={`${c.dataVenda}:${c.hora}:${c.formaRotulo}:${c.valorCent}:${c.status}`}
                        className="border-t border-gray-100"
                      >
                        <td className="px-2 py-2">
                          {diaMes(c.dataVenda)} às {c.hora}
                          <p className="text-xs text-gray-500">
                            {c.status}
                            {c.motivo ? ` · ${c.motivo}` : ""}
                          </p>
                        </td>
                        <td className="px-2 py-2">
                          {c.canceladoEm ? diaMes(c.canceladoEm) : "—"}
                        </td>
                        <td className="px-2 py-2">{c.formaRotulo}</td>
                        <td className="px-2 py-2 text-right whitespace-nowrap">
                          {centavosSemSimbolo(c.valorCent)}
                        </td>
                        <td className="px-2 py-2">—</td>
                        <td className="px-2 py-2">—</td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
              <p className="text-xs text-gray-500 mt-2">
                O efeito no valor que cai ainda não é calculado.
              </p>
            </>
          )}
        </div>

        {atencao.outros.length > 0 && (
          <ul className="space-y-1 text-sm text-gray-700 list-disc ml-5">
            {atencao.outros.map((texto) => (
              <li key={texto}>{texto}</li>
            ))}
          </ul>
        )}
      </div>
    </CartaoBase>
  );
}
