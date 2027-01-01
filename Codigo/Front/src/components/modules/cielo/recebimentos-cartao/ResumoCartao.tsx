import type { CieloResumo } from "@/types/cielo/cieloType";
import {
  centavosParaReais,
  diaSemanaEData,
  intervaloCurto,
  percentual,
  taxaComMenos,
  tituloAmanha,
} from "@/utils/cielo/cieloFormat";
import CartaoBase from "./CartaoBase";

interface ResumoCartaoProps {
  resumo: CieloResumo;
  periodoInicio: string | null;
  periodoFim: string | null;
}

function Caixa({
  titulo,
  valor,
  texto,
  destaque,
  corValor,
}: {
  titulo: string;
  valor: string;
  texto?: string;
  destaque?: boolean;
  corValor?: string;
}) {
  return (
    <div
      className={`rounded-lg border p-4 ${
        destaque ? "bg-green-50 border-green-200" : "bg-white border-gray-200"
      }`}
    >
      <p className="text-sm text-gray-600">{titulo}</p>
      <p className={`text-2xl font-bold mt-1 ${corValor ?? "text-gray-800"}`}>
        {valor}
      </p>
      {texto && <p className="text-xs text-gray-500 mt-1">{texto}</p>}
    </div>
  );
}

export default function ResumoCartao({
  resumo,
  periodoInicio,
  periodoFim,
}: ResumoCartaoProps) {
  const periodo =
    periodoInicio && periodoFim
      ? intervaloCurto(periodoInicio, periodoFim)
      : "";
  return (
    <CartaoBase
      titulo="Resumo do período"
      apoio={`${periodo}. Do que você vendeu até o que chega na conta.`}
    >
      <div className="grid grid-cols-1 sm:grid-cols-3 gap-4">
        <Caixa
          titulo="Vendido (bruto)"
          valor={centavosParaReais(resumo.vendidoBrutoCent)}
          texto={`${resumo.qtdVendas} ${
            resumo.qtdVendas === 1 ? "venda aprovada" : "vendas aprovadas"
          }`}
        />
        <Caixa
          titulo="Taxas descontadas"
          valor={taxaComMenos(resumo.taxasCent)}
          corValor="text-red-600"
          texto={`${percentual(resumo.percentualTaxa)} do vendido`}
        />
        <Caixa
          titulo="Líquido na conta"
          valor={centavosParaReais(resumo.liquidoCent)}
          destaque
          texto={
            resumo.liquidoEstimadoCent > 0
              ? `${centavosParaReais(resumo.liquidoEstimadoCent)} é estimado`
              : undefined
          }
        />
      </div>
      <div className="grid grid-cols-1 sm:grid-cols-3 gap-4 mt-4">
        <Caixa titulo="Já caiu" valor={centavosParaReais(resumo.jaCaiuCent)} />
        <Caixa
          titulo="Ainda vai cair"
          valor={centavosParaReais(resumo.aindaVaiCairCent)}
        />
        <Caixa
          titulo={tituloAmanha(resumo.amanha.data)}
          valor={centavosParaReais(resumo.amanha.liquidoCent)}
          texto={
            resumo.proximoPagamento
              ? `Próximo pagamento: ${diaSemanaEData(
                  resumo.proximoPagamento.data,
                )}, ${centavosParaReais(resumo.proximoPagamento.liquidoCent)}`
              : undefined
          }
        />
      </div>
    </CartaoBase>
  );
}
