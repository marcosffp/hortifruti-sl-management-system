import { ChevronDown } from "lucide-react";
import type { CieloRecusada } from "@/types/cielo/cieloType";
import { centavosSemSimbolo, diaMes } from "@/utils/cielo/cieloFormat";
import { Selo } from "./CartaoBase";

const AJUDA_REFEITA =
  "Encontramos uma venda de mesmo valor logo depois. Pode ser coincidência.";

/** Recolhido por padrão. */
export default function RecusadasCartao({
  recusadas,
}: {
  recusadas: CieloRecusada[];
}) {
  return (
    <details className="group bg-white rounded-lg shadow-sm p-4 sm:p-6">
      <summary className="flex cursor-pointer list-none items-center gap-2 text-lg font-semibold text-gray-800">
        <ChevronDown
          className="w-5 h-5 transition-transform group-open:rotate-180"
          aria-hidden="true"
        />
        Vendas recusadas ({recusadas.length})
      </summary>

      {recusadas.length === 0 ? (
        <p className="text-sm text-gray-600 mt-4">Nenhuma venda recusada.</p>
      ) : (
        <div className="overflow-x-auto mt-4">
          <table className="w-full text-sm">
            <thead>
              <tr className="text-left text-gray-500">
                <th scope="col" className="px-2 py-2 font-medium">
                  Data
                </th>
                <th scope="col" className="px-2 py-2 font-medium">
                  Hora
                </th>
                <th scope="col" className="px-2 py-2 font-medium">
                  Forma
                </th>
                <th scope="col" className="px-2 py-2 font-medium">
                  Bandeira
                </th>
                <th scope="col" className="px-2 py-2 font-medium text-right">
                  Valor
                </th>
                <th scope="col" className="px-2 py-2 font-medium">
                  Motivo
                </th>
                <th scope="col" className="px-2 py-2 font-medium">
                  Venda igual depois
                </th>
                <th scope="col" className="px-2 py-2 font-medium">
                  Situação
                </th>
              </tr>
            </thead>
            <tbody>
              {recusadas.map((r) => (
                <tr key={r.vendaId} className="border-t border-gray-100">
                  <td className="px-2 py-2 whitespace-nowrap">
                    {diaMes(r.data)}
                  </td>
                  <td className="px-2 py-2">{r.hora}</td>
                  <td className="px-2 py-2">{r.formaRotulo}</td>
                  <td className="px-2 py-2">{r.bandeira ?? "—"}</td>
                  <td className="px-2 py-2 text-right whitespace-nowrap">
                    {centavosSemSimbolo(r.valorCent)}
                  </td>
                  <td className="px-2 py-2">{r.motivo ?? "—"}</td>
                  <td className="px-2 py-2">
                    {r.refeitaPor
                      ? `${r.refeitaPor.hora} · ${r.refeitaPor.formaRotulo} · ${centavosSemSimbolo(
                          r.refeitaPor.valorCent,
                        )}`
                      : "nenhuma"}
                  </td>
                  <td className="px-2 py-2">
                    {r.refeita ? (
                      <Selo cor="verde" title={AJUDA_REFEITA}>
                        refeita
                      </Selo>
                    ) : (
                      <Selo cor="vermelho">sem nova venda</Selo>
                    )}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
          <p className="text-xs text-gray-500 mt-2">{AJUDA_REFEITA}</p>
        </div>
      )}
    </details>
  );
}
