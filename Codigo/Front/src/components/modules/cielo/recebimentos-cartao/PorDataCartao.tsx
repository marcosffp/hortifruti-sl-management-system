import type { CieloDataPagamento } from "@/types/cielo/cieloType";
import {
  centavosSemSimbolo,
  diaSemanaEData,
  taxaEmTabela,
} from "@/utils/cielo/cieloFormat";
import CartaoBase, { Selo } from "./CartaoBase";

export default function PorDataCartao({
  datas,
}: {
  datas: CieloDataPagamento[];
}) {
  return (
    <CartaoBase
      titulo="O que vai cair, por data"
      apoio={'O valor de "Cai na conta" já tem as taxas descontadas.'}
    >
      {datas.length === 0 ? (
        <p className="text-sm text-gray-600">
          Nada previsto para os próximos dias.
        </p>
      ) : (
        <div className="space-y-4">
          {datas.map((d) => (
            <div key={d.data} className="rounded-lg border border-gray-200">
              <div className="flex flex-wrap items-start justify-between gap-2 p-4 border-b border-gray-100">
                <div>
                  <p className="font-semibold text-gray-800 flex items-center gap-2">
                    {diaSemanaEData(d.data)}
                    {d.rotulo === "hoje" && <Selo cor="verde">Hoje</Selo>}
                    {d.rotulo === "amanha" && <Selo cor="verde">Amanhã</Selo>}
                  </p>
                  <p className="text-xs text-gray-500 mt-0.5">
                    Vendido {centavosSemSimbolo(d.brutoCent)} − taxas{" "}
                    {centavosSemSimbolo(-d.taxaCent)}
                  </p>
                </div>
                <div className="text-right">
                  <p className="text-xs text-gray-500">Cai na conta</p>
                  <p className="text-xl font-bold text-green-700">
                    R$ {centavosSemSimbolo(d.liquidoCent)}
                  </p>
                </div>
              </div>
              <div className="overflow-x-auto">
                <table className="w-full text-sm">
                  <thead>
                    <tr className="text-left text-gray-500">
                      <th scope="col" className="px-4 py-2 font-medium">
                        Forma
                      </th>
                      <th
                        scope="col"
                        className="px-4 py-2 font-medium text-right"
                      >
                        Bruto
                      </th>
                      <th
                        scope="col"
                        className="px-4 py-2 font-medium text-right"
                      >
                        Taxa
                      </th>
                      <th
                        scope="col"
                        className="px-4 py-2 font-medium text-right"
                      >
                        Cai na conta
                      </th>
                    </tr>
                  </thead>
                  <tbody>
                    {d.linhas.map((l) => (
                      <tr
                        key={`${l.forma}:${l.formaRotulo}:${l.estimado}`}
                        className="border-t border-gray-100 align-top"
                      >
                        <td className="px-4 py-2">
                          <span className="font-medium text-gray-800">
                            {l.formaRotulo}
                          </span>{" "}
                          {l.estimado && <Selo cor="amarelo">estimado</Selo>}
                          <p className="text-xs text-gray-500">
                            {l.vendasTexto}
                          </p>
                        </td>
                        <td className="px-4 py-2 text-right whitespace-nowrap">
                          {centavosSemSimbolo(l.brutoCent)}
                        </td>
                        <td className="px-4 py-2 text-right whitespace-nowrap">
                          {taxaEmTabela(l.taxaCent)}
                        </td>
                        <td className="px-4 py-2 text-right whitespace-nowrap font-medium">
                          {centavosSemSimbolo(l.liquidoCent)}
                        </td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            </div>
          ))}
        </div>
      )}
    </CartaoBase>
  );
}
