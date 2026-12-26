"use client";

import { useCallback, useEffect, useRef, useState } from "react";
import { isAbortError } from "@/utils/common/httpError";

/**
 * Consultas "a última vence" — complemento do `useOperationTracker`.
 *
 * O contador de loading do `useOperationTracker` resolve operações SIMULTÂNEAS, mas sozinho não
 * impede que uma resposta antiga sobrescreva uma mais recente. Aqui cada consulta tem uma CHAVE:
 * - uma nova chamada com a mesma chave cancela a anterior (`AbortSignal`) e a antiga NUNCA entrega
 *   dados — sua promessa rejeita com `AbortError`, mesmo que o serviço ignore o sinal;
 * - consultas com chaves diferentes não interferem entre si;
 * - todas as consultas são canceladas ao desmontar o componente;
 * - o loading (`isFetching`) é um contador: consulta substituída libera o seu na hora.
 *
 * Só para LEITURAS. Escritas nunca devem ser canceladas: o servidor pode já tê-las processado.
 * Quem chama deve ignorar `AbortError` (`isAbortError`), que não é falha de comunicação.
 */

interface QueryToken {
  controller: AbortController;
}

export function supersededError() {
  return new DOMException(
    "Consulta substituída por uma mais recente",
    "AbortError",
  );
}

/**
 * Rejeita assim que `signal` abortar, mesmo que `promise` ainda não tenha terminado. Garante que uma
 * consulta substituída libera o loading na hora, sem depender de o serviço respeitar o sinal.
 */
export function rejectOnAbort<T>(
  promise: Promise<T>,
  signal: AbortSignal,
): Promise<T> {
  return new Promise<T>((resolve, reject) => {
    const onAbort = () => reject(signal.reason ?? supersededError());
    if (signal.aborted) {
      onAbort();
      return;
    }
    signal.addEventListener("abort", onAbort, { once: true });
    promise.then(
      (value) => {
        signal.removeEventListener("abort", onAbort);
        resolve(value);
      },
      (error) => {
        signal.removeEventListener("abort", onAbort);
        reject(error);
      },
    );
  });
}

export interface LatestQueryOptions {
  /** Chamado ao iniciar a consulta (ex.: limpar o erro anterior). */
  onStart?: () => void;
  /** Chamado só para falha REAL da consulta vigente: nunca para cancelamento nem consulta substituída. */
  onError?: (error: unknown) => void;
  /** Sinal do chamador (ex.: um `AbortController` do efeito): cancelá-lo cancela esta consulta. */
  signal?: AbortSignal;
}

export function useLatestQuery<K extends string = string>() {
  const [fetching, setFetching] = useState(0);
  const queries = useRef(new Map<K, QueryToken>());

  useEffect(() => {
    const active = queries.current;
    return () => {
      for (const token of active.values()) token.controller.abort();
      active.clear();
    };
  }, []);

  const query = useCallback(
    async <T>(
      key: K,
      run: (signal: AbortSignal) => Promise<T>,
      options: LatestQueryOptions = {},
    ): Promise<T> => {
      queries.current.get(key)?.controller.abort(supersededError());
      const token: QueryToken = { controller: new AbortController() };
      queries.current.set(key, token);
      const isCurrent = () => queries.current.get(key) === token;

      const external = options.signal;
      const forward = () => token.controller.abort(external?.reason);
      if (external?.aborted) forward();
      else external?.addEventListener("abort", forward, { once: true });

      setFetching((n) => n + 1);
      options.onStart?.();
      try {
        const data = await rejectOnAbort(
          run(token.controller.signal),
          token.controller.signal,
        );
        // Resposta que resolveu no mesmo instante em que a consulta foi trocada: descarta.
        if (!isCurrent()) throw supersededError();
        return data;
      } catch (error) {
        if (isCurrent() && !isAbortError(error)) options.onError?.(error);
        throw error;
      } finally {
        external?.removeEventListener("abort", forward);
        if (isCurrent()) queries.current.delete(key);
        setFetching((n) => n - 1);
      }
    },
    [],
  );

  return { query, isFetching: fetching > 0 };
}
