import { ChevronDown } from "lucide-react";
import type { CieloJaCaiu } from "@/types/cielo/cieloType";
import {
  centavosParaReais,
  centavosSemSimbolo,
  diaMes,
  intervaloCurto,
  taxaEmTabela,
} from "@/utils/cielo/cieloFormat";
import { Selo } from "./CartaoBase";

/** Recolhido por padrão; usa <details> para funcionar com teclado e leitor de tela. */
export default function JaCaiuCartao({ jaCaiu }: { jaCaiu: CieloJaCaiu }) {
  const datas = jaCaiu.linhas.map((l) => l.dataPagamento).sort();
  const periodo =
    datas.length > 0
      ? ` (${intervaloCurto(datas[0], datas[datas.length - 1])})`
      : "";
  return (
    <details className="group bg-white rounded-lg shadow-sm p-4 sm:p-6">
      <summary className="flex cursor-pointer list-none items-center justify-between gap-2">
        <span className="text-lg font-semibold text-gray-800 flex items-center gap-2">
          <ChevronDown
            className="w-5 h-5 transition-transform group-open:rotate-180"
            aria-hidden="true"
          />
          Já caiu{periodo}
        </span>
        <span className="text-lg font-bold text-gray-800">
          {centavosParaReais(jaCaiu.totalLiquidoCent)}
        </span>
      </summary>

      <div className="mt-4">
        <p className="text-sm text-gray-600">
          Vendido {centavosSemSimbolo(jaCaiu.brutoCent)} − taxas{" "}
          {centavosSemSimbolo(-jaCaiu.taxaCent)}.
        </p>
        <p className="text-xs text-gray-500 mt-1">
          Data de pagamento prevista pela Cielo já passou. Não confirma a
          entrada no banco.
        </p>
        {jaCaiu.linhas.length === 0 ? (
          <p className="text-sm text-gray-600 mt-3">
            Nada caiu ainda neste período.
          </p>
        ) : (
          <div className="overflow-x-auto mt-3">
            <table className="w-full text-sm">
              <thead>
                <tr className="text-left text-gray-500">
                  <th scope="col" className="px-2 py-2 font-medium">
                    Caiu em
                  </th>
                  <th scope="col" className="px-2 py-2 font-medium text-right">
                    Bruto
                  </th>
                  <th scope="col" className="px-2 py-2 font-medium text-right">
                    Taxa
                  </th>
                  <th scope="col" className="px-2 py-2 font-medium text-right">
                    Caiu na conta
                  </th>
                </tr>
              </thead>
              <tbody>
                {jaCaiu.linhas.map((l) => (
                  <tr
                    key={`${l.dataPagamento}:${l.forma}:${l.formaRotulo}:${l.estimado}`}
                    className="border-t border-gray-100 align-top"
                  >
                    <td className="px-2 py-2">
                      {diaMes(l.dataPagamento)} · {l.formaRotulo}{" "}
                      {l.estimado && <Selo cor="amarelo">estimado</Selo>}
                      <p className="text-xs text-gray-500">{l.vendasTexto}</p>
                    </td>
                    <td className="px-2 py-2 text-right whitespace-nowrap">
                      {centavosSemSimbolo(l.brutoCent)}
                    </td>
                    <td className="px-2 py-2 text-right whitespace-nowrap">
                      {taxaEmTabela(l.taxaCent)}
                    </td>
                    <td className="px-2 py-2 text-right whitespace-nowrap font-medium">
                      {centavosSemSimbolo(l.liquidoCent)}
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </div>
    </details>
  );
}
