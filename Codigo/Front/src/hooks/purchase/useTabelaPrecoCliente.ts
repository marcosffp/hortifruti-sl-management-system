"use client";

import { useCallback, useRef, useState } from "react";
import { tabelaPrecoClienteService } from "@/services/purchase/tabelaPrecoClienteService";
import type {
  TabelaPrecoClienteResponse,
  TabelaPrecoClienteResumo,
  TabelaPrecoImportResponse,
} from "@/types/purchase/tabelaPrecoClienteType";
import { downloadBlob, MIME_TYPES } from "@/utils/common/fileDownload";
import { isAbortError } from "@/utils/common/httpError";
import { useLatestQuery } from "../common/useLatestQuery";
import { useOperationTracker } from "../operation/useOperationTracker";

// Todas as funções expostas são ESTÁVEIS (`useCallback` sem depender de `tabela`): leem a tabela
// atual por referência. Do contrário, uma referência nova a cada render faria qualquer `useEffect`
// de quem consome este hook (ex.: a página carregando o histórico ao trocar de cliente) reexecutar
// em loop, e uma operação disparada para a tabela A continuaria usando o `tabela.id` capturado
// mesmo depois de o usuário abrir a tabela B.
export function useTabelaPrecoCliente() {
  const [tabela, setTabela] = useState<TabelaPrecoClienteResponse | null>(null);
  const [historico, setHistorico] = useState<TabelaPrecoClienteResumo[]>([]);

  // Tabela atualmente mostrada (ou em carregamento): só ela pode receber respostas.
  const tabelaRef = useRef<TabelaPrecoClienteResponse | null>(null);
  const currentId = useRef<number | null>(null);

  const { query, isFetching } = useLatestQuery<"tabela" | "historico">();
  const { isLoading: isWriting, track } = useOperationTracker();

  const applyTabela = useCallback((nova: TabelaPrecoClienteResponse) => {
    tabelaRef.current = nova;
    currentId.current = nova.id;
    setTabela(nova);
  }, []);

  /** Resposta de uma operação sobre a tabela `nova.id`: só vale se ela ainda é a tabela mostrada. */
  const applyIfCurrent = useCallback(
    (nova: TabelaPrecoClienteResponse) => {
      if (nova.id === currentId.current) applyTabela(nova);
      return nova;
    },
    [applyTabela],
  );

  const carregarTabela = useCallback(
    async (tabelaId: number): Promise<void> => {
      currentId.current = tabelaId;
      try {
        // "A última vence": abrir a tabela B cancela o carregamento da A.
        const resposta = await query("tabela", (signal) =>
          tabelaPrecoClienteService.buscarTabela(tabelaId, signal),
        );
        applyTabela(resposta);
      } catch (error) {
        if (isAbortError(error)) return; // substituída por outra tabela ou tela desmontada
        throw error;
      }
    },
    [query, applyTabela],
  );

  const importar = useCallback(
    (clienteId: number, file: File): Promise<TabelaPrecoImportResponse> =>
      track(async () => {
        const resposta = await tabelaPrecoClienteService.importar(
          clienteId,
          file,
        );
        await carregarTabela(resposta.tabelaPrecoClienteId);
        return resposta;
      }),
    [track, carregarTabela],
  );

  const carregarHistorico = useCallback(
    async (clienteId: number): Promise<void> => {
      try {
        const resposta = await query("historico", (signal) =>
          tabelaPrecoClienteService.listarPorCliente(clienteId, signal),
        );
        setHistorico(resposta);
      } catch (error) {
        if (isAbortError(error)) return;
        throw error;
      }
    },
    [query],
  );

  const confirmarItem = useCallback(
    async (itemId: number, fiscalProductCode: string): Promise<void> => {
      const atual = tabelaRef.current;
      if (!atual) return;
      const resposta = await tabelaPrecoClienteService.confirmarItem(
        atual.id,
        itemId,
        fiscalProductCode,
      );
      applyIfCurrent(resposta);
    },
    [applyIfCurrent],
  );

  const marcarSemCorrespondencia = useCallback(
    async (itemId: number): Promise<void> => {
      const atual = tabelaRef.current;
      if (!atual) return;
      const resposta = await tabelaPrecoClienteService.marcarSemCorrespondencia(
        atual.id,
        itemId,
      );
      applyIfCurrent(resposta);
    },
    [applyIfCurrent],
  );

  const confirmarEmLote = useCallback(async (): Promise<number> => {
    const atual = tabelaRef.current;
    if (!atual) return 0;
    const confirmados = await tabelaPrecoClienteService.confirmarEmLote(
      atual.id,
    );
    // Só recarrega se o usuário continua na mesma tabela: não o puxa de volta para a antiga.
    if (currentId.current === atual.id) await carregarTabela(atual.id);
    return confirmados;
  }, [carregarTabela]);

  const confirmarTabela = useCallback(async (): Promise<void> => {
    const atual = tabelaRef.current;
    if (!atual) return;
    applyIfCurrent(await tabelaPrecoClienteService.confirmarTabela(atual.id));
  }, [applyIfCurrent]);

  const duplicar = useCallback(
    (
      competenciaMes: number,
      competenciaAno: number,
    ): Promise<TabelaPrecoClienteResponse | null> =>
      track(async () => {
        const atual = tabelaRef.current;
        if (!atual) return null;
        const resposta = await tabelaPrecoClienteService.duplicar(
          atual.id,
          competenciaMes,
          competenciaAno,
        );
        // A cópia só vira a tabela mostrada se o usuário ainda está olhando a original.
        if (currentId.current === atual.id) applyTabela(resposta);
        return resposta;
      }),
    [track, applyTabela],
  );

  const exportarCsv = useCallback(async (): Promise<void> => {
    const atual = tabelaRef.current;
    if (!atual) return;
    const blob = await tabelaPrecoClienteService.exportarCsv(atual.id);
    downloadBlob(
      blob,
      `tabela-preco-cliente-${atual.competenciaAno}-${atual.competenciaMes}.csv`,
      { mimeType: MIME_TYPES.csv },
    );
  }, []);

  const exportarPdf = useCallback(async (): Promise<void> => {
    const atual = tabelaRef.current;
    if (!atual) return;
    const blob = await tabelaPrecoClienteService.exportarPdf(atual.id);
    downloadBlob(
      blob,
      `tabela-preco-cliente-${atual.competenciaAno}-${atual.competenciaMes}.pdf`,
      { mimeType: MIME_TYPES.pdf },
    );
  }, []);

  return {
    isLoading: isFetching || isWriting,
    tabela,
    historico,
    importar,
    carregarTabela,
    carregarHistorico,
    confirmarItem,
    marcarSemCorrespondencia,
    confirmarEmLote,
    confirmarTabela,
    duplicar,
    exportarCsv,
    exportarPdf,
  };
}
