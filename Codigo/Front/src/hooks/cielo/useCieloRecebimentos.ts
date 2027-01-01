"use client";

import { useCallback, useEffect, useState } from "react";
import { cieloService } from "@/services/cielo/cieloService";
import type { CieloRecebimentos } from "@/types/cielo/cieloType";
import { getErrorMessage } from "@/types/common/errorType";
import { isAbortError } from "@/utils/common/httpError";
import { useLatestQuery } from "../common/useLatestQuery";

export function useCieloRecebimentos() {
  const [dados, setDados] = useState<CieloRecebimentos | null>(null);
  const [erro, setErro] = useState<string | null>(null);
  const [carregouAlgumaVez, setCarregouAlgumaVez] = useState(false);
  const { query, isFetching } = useLatestQuery();

  // `recarregar` repetido (clique duplo) ou desmontagem: só a última consulta atualiza a tela.
  const carregar = useCallback(async () => {
    try {
      const resultado = await query(
        "recebimentos",
        (signal) => cieloService.consultar(signal),
        { onStart: () => setErro(null) },
      );
      setDados(resultado);
    } catch (e) {
      if (isAbortError(e)) return;
      setErro(getErrorMessage(e));
    } finally {
      setCarregouAlgumaVez(true);
    }
  }, [query]);

  useEffect(() => {
    void carregar();
  }, [carregar]);

  // Antes da 1ª resposta, a tela já está "carregando" (a consulta começa no efeito, depois do render).
  return {
    dados,
    isLoading: isFetching || !carregouAlgumaVez,
    erro,
    recarregar: carregar,
  };
}
