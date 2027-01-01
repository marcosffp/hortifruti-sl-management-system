"use client";

import { useCallback } from "react";
import {
  type ConfirmarCapturaRequest,
  capturaNotaService,
} from "@/services/purchase/capturaNotaService";
import { useOperationTracker } from "../operation/useOperationTracker";

export function useCapturaNota() {
  const { isLoading, error, track } = useOperationTracker();

  const run = track;

  const fetchPendentes = useCallback(
    () => run(() => capturaNotaService.fetchPendentes()),
    [run],
  );

  const fetchImagem = useCallback(
    (capturaId: number) => run(() => capturaNotaService.fetchImagem(capturaId)),
    [run],
  );

  const descartar = useCallback(
    (capturaId: number) => run(() => capturaNotaService.descartar(capturaId)),
    [run],
  );

  const reprocessar = useCallback(
    (capturaId: number) => run(() => capturaNotaService.reprocessar(capturaId)),
    [run],
  );

  const confirmar = useCallback(
    (capturaId: number, payload: ConfirmarCapturaRequest) =>
      run(() => capturaNotaService.confirmar(capturaId, payload)),
    [run],
  );

  const buscarPrecosVigentes = useCallback(
    (clienteId: number, data: string) =>
      capturaNotaService.buscarPrecosVigentes(clienteId, data),
    [],
  );

  return {
    fetchPendentes,
    fetchImagem,
    descartar,
    reprocessar,
    confirmar,
    buscarPrecosVigentes,
    isLoading,
    error,
  };
}
