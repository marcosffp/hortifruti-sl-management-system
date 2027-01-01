import { useCallback, useEffect, useRef, useState } from "react";
import { combinedScoreService } from "@/services/purchase/combinedScoreService";
import type { BilletResponse } from "@/types/billet/billetType";
import type { InvoiceResponseGet } from "@/types/invoice/invoiceType";
import type { ClientResponse } from "@/types/purchase/clientType";
import { toCivilDate, todaySaoPaulo } from "@/utils/common/dateUtils";
import { logError } from "@/utils/common/logger";
import { showError } from "@/utils/common/toastUtils";
import type { ScoreWithBilletInfo } from "./types";

export function deriveStatusFromBillet(
  currentStatus: string,
  billetInfo: BilletResponse,
): string {
  const billetStatus = billetInfo.situacaoBoleto.toLowerCase();
  if (billetStatus.includes("liquidado") || billetStatus.includes("pago")) {
    return "PAID";
  }
  if (billetStatus.includes("cancelado") || billetStatus.includes("baixado")) {
    return "CANCELLED";
  }
  if (billetStatus.includes("aberto") || billetStatus.includes("pendente")) {
    // Vencimento é data civil: só está vencido depois do dia (o dia do vencimento ainda é válido).
    const vencimento = toCivilDate(billetInfo.dataVencimento);
    if (!vencimento) return currentStatus;
    return vencimento < todaySaoPaulo() ? "OVERDUE" : "PENDING";
  }
  return currentStatus;
}

interface UseCombinedScoresParams {
  clientId?: number;
  refreshKey?: number;
  getBilletInfo: (combinedScoreId: number) => Promise<BilletResponse | null>;
  getInvoiceInfo: (ref: string) => Promise<InvoiceResponseGet>;
  getClientById: (clientId: number) => Promise<ClientResponse>;
}

export function useCombinedScores({
  clientId,
  refreshKey,
  getBilletInfo,
  getInvoiceInfo,
  getClientById,
}: UseCombinedScoresParams) {
  const [scores, setScores] = useState<ScoreWithBilletInfo[]>([]);
  const [loading, setLoading] = useState(false);
  const [page, setPage] = useState(0);
  const [totalPages, setTotalPages] = useState(0);
  const [client, setClient] = useState<ClientResponse | null>(null);

  // Só a consulta mais recente pode atualizar a tela: trocar de cliente/página enquanto uma consulta
  // anterior ainda busca boletos e notas um a um não pode deixar a resposta velha sobrescrever a nova.
  const latestRequest = useRef(0);

  useEffect(
    () => () => {
      latestRequest.current += 1; // desmontagem invalida qualquer consulta em andamento
    },
    [],
  );

  const fetchScores = useCallback(async () => {
    const requestId = ++latestRequest.current;
    const isCurrent = () => requestId === latestRequest.current;

    if (!clientId) {
      setScores([]);
      setLoading(false);
      return;
    }

    setLoading(true);
    try {
      const data = await combinedScoreService.fetchCombinedScores(
        clientId,
        page,
        20,
      );

      const scoresWithInfo = await Promise.all(
        data.content.map(async (score) => {
          let billetInfo: BilletResponse | null = null;
          let invoiceInfo: InvoiceResponseGet | null = null;
          let status = score.status;

          if (score.hasBillet) {
            try {
              billetInfo = await getBilletInfo(score.id);
              if (billetInfo) {
                status = deriveStatusFromBillet(status, billetInfo);
              }
            } catch (error) {
              logError(`Erro ao buscar info do boleto ${score.id}:`, error);
            }
          }

          if (score.hasInvoice && score.invoiceRef) {
            try {
              invoiceInfo = await getInvoiceInfo(score.invoiceRef);
            } catch (error) {
              logError(
                `Erro ao buscar info da nota fiscal ${score.id}:`,
                error,
              );
            }
          }

          return {
            ...score,
            status,
            billetInfo,
            invoiceInfo,
            invoiceRef: score.invoiceRef,
          };
        }),
      );

      if (!isCurrent()) return;
      setScores(scoresWithInfo);
      setTotalPages(data.totalPages);
    } catch (error) {
      if (!isCurrent()) return;
      showError("Erro ao carregar agrupamentos");
      logError("Erro em useCombinedScores:", error);
    } finally {
      if (isCurrent()) setLoading(false);
    }
  }, [clientId, page, getBilletInfo, getInvoiceInfo]);

  // biome-ignore lint/correctness/useExhaustiveDependencies: refreshKey é intencionalmente não usado dentro do efeito — existe só para forçar nova consulta quando o pai o incrementa
  useEffect(() => {
    fetchScores();
  }, [fetchScores, refreshKey]);

  useEffect(() => {
    if (!clientId) {
      setClient(null);
      return;
    }
    let cancelled = false;
    getClientById(clientId)
      .then((found) => {
        if (!cancelled) setClient(found);
      })
      .catch((error) => {
        if (cancelled) return;
        logError("Erro ao buscar cliente:", error);
        setClient(null);
      });
    return () => {
      cancelled = true;
    };
  }, [clientId, getClientById]);

  return {
    scores,
    loading,
    page,
    setPage,
    totalPages,
    client,
    refetch: fetchScores,
  };
}
