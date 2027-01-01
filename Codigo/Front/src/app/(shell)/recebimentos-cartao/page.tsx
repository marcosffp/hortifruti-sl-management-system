"use client";

import { AlertTriangle, CreditCard } from "lucide-react";
import RoleGuard from "@/components/auth/RoleGuard";
import AjudaCartao from "@/components/modules/cielo/recebimentos-cartao/AjudaCartao";
import AtencaoCartao from "@/components/modules/cielo/recebimentos-cartao/AtencaoCartao";
import JaCaiuCartao from "@/components/modules/cielo/recebimentos-cartao/JaCaiuCartao";
import PorDataCartao from "@/components/modules/cielo/recebimentos-cartao/PorDataCartao";
import RecusadasCartao from "@/components/modules/cielo/recebimentos-cartao/RecusadasCartao";
import ResumoCartao from "@/components/modules/cielo/recebimentos-cartao/ResumoCartao";
import UploadCartao from "@/components/modules/cielo/recebimentos-cartao/UploadCartao";
import Button from "@/components/ui/Button";
import Loading from "@/components/ui/Loading";
import { useCieloRecebimentos } from "@/hooks/cielo/useCieloRecebimentos";
import { maiorData, menorData } from "@/utils/cielo/cieloFormat";

export default function RecebimentosCartaoPage() {
  const { dados, isLoading, erro, recarregar } = useCieloRecebimentos();

  const carga = dados?.carga ?? null;
  const temDados = carga !== null && dados?.resumo != null;
  // Avisos (A01 etc.) ficam visíveis enquanto os dados estiverem carregados; "INFO" é só log.
  const avisos = (carga?.avisos ?? []).filter((a) => a.codigo !== "INFO");

  return (
    <RoleGuard roles="MANAGER">
      <div className="page-container flex flex-col min-h-full">
        <div className="mb-6">
          <h1 className="page-title flex items-center gap-2">
            <CreditCard className="w-8 h-8 text-green-700" aria-hidden="true" />
            Recebimentos de cartão
          </h1>
          <p className="text-gray-600 mt-1">
            Quanto você vendeu, quanto vai cair na conta e quando.
          </p>
        </div>

        <div className="space-y-6 w-full max-w-[1800px]">
          {isLoading && !dados && (
            <div className="py-10 flex justify-center" aria-live="polite">
              <Loading />
            </div>
          )}

          {erro && !isLoading && (
            <div
              role="alert"
              className="rounded-md border border-red-300 bg-red-50 p-4 text-sm text-red-800"
            >
              <p>Não foi possível carregar os dados. Tente de novo.</p>
              <div className="mt-3">
                <Button variant="outline" size="sm" onClick={recarregar}>
                  Tentar novamente
                </Button>
              </div>
            </div>
          )}

          {temDados && avisos.length > 0 && (
            <div
              role="status"
              className="rounded-md border border-yellow-400 bg-yellow-50 p-3 text-sm text-yellow-900 flex gap-2"
            >
              <AlertTriangle
                className="w-5 h-5 shrink-0 text-yellow-600"
                aria-hidden="true"
              />
              <div>
                {avisos.map((a) => (
                  <p key={`${a.codigo}:${a.mensagem}`}>{a.mensagem}</p>
                ))}
              </div>
            </div>
          )}

          {/* Duas colunas independentes (sem alinhar linhas): cada cartão sobe até colar no anterior. */}
          <div className="grid grid-cols-1 xl:grid-cols-2 gap-6 items-start">
            <div className="space-y-6">
              <UploadCartao
                carga={carga}
                hoje={dados?.hoje ?? null}
                onAtualizado={recarregar}
              />
              {temDados && <PorDataCartao datas={dados.datas} />}
            </div>
            {temDados && dados.resumo && dados.jaCaiu && dados.atencao && (
              <div className="space-y-6">
                <ResumoCartao
                  resumo={dados.resumo}
                  periodoInicio={menorData(
                    carga.historicoInicio,
                    carga.hojeData,
                  )}
                  periodoFim={maiorData(carga.historicoFim, carga.hojeData)}
                />
                <AtencaoCartao atencao={dados.atencao} />
                <JaCaiuCartao jaCaiu={dados.jaCaiu} />
                <RecusadasCartao recusadas={dados.recusadas} />
                <AjudaCartao />
              </div>
            )}
          </div>

          {!isLoading && !erro && dados && !temDados && (
            <p className="text-sm text-gray-600">
              Envie os relatórios da Cielo para ver quanto vai cair na sua
              conta.
            </p>
          )}

          {!temDados && <AjudaCartao />}
        </div>
      </div>
    </RoleGuard>
  );
}
