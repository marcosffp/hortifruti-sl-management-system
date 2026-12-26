import { ChevronDown } from "lucide-react";

export default function AjudaCartao() {
  return (
    <details className="group bg-white rounded-lg shadow-sm p-4 sm:p-6">
      <summary className="flex cursor-pointer list-none items-center gap-2 text-lg font-semibold text-gray-800">
        <ChevronDown
          className="w-5 h-5 transition-transform group-open:rotate-180"
          aria-hidden="true"
        />
        Como ler esta tela
      </summary>
      <ul className="mt-4 space-y-2 text-sm text-gray-700 list-disc ml-5">
        <li>
          <strong>Vendido (bruto):</strong> o que os clientes pagaram.
        </li>
        <li>
          <strong>Taxas:</strong> o que a Cielo cobra.
        </li>
        <li>
          <strong>Líquido:</strong> o que chega na sua conta.
        </li>
        <li>
          <strong>Estimado:</strong> vendas de hoje ainda sem o valor final da
          Cielo. Quando você enviar o relatório do histórico desse dia, o valor
          passa a ser o exato. A taxa é uma média e pode diferir alguns
          centavos.
        </li>
        <li>
          Pix cai no mesmo dia; débito no dia útil seguinte; crédito e vales
          seguem o calendário da Cielo.
        </li>
      </ul>
    </details>
  );
}
