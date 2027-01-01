"use client";

import { useCallback, useRef, useState } from "react";
import { statementApiService } from "@/services/finance/statementApiService";
import {
  DEFAULT_RESOLVE_DELAYS_MS,
  resolveItem,
} from "@/services/operation/operationResolution";
import {
  type OperationItem,
  operationService,
} from "@/services/operation/operationService";
import { getErrorMessage } from "@/types/common/errorType";
import { downloadBlob, MIME_TYPES } from "@/utils/common/fileDownload";
import {
  isApiError,
  isGatewayFailure,
  isOutcomeUncertain,
} from "@/utils/common/httpError";
import { newOperationKey } from "@/utils/operation/idempotency";

/**
 * Estado da importação de extratos (visão do usuário):
 * - `idle`: nada em andamento nem resultado a mostrar;
 * - `processing`: há importação em curso (o resultado do banco em andamento é aguardado);
 * - `succeeded`: confirmada (inclusive "período já processado");
 * - `failed`: falha CONFIRMADA (o backend recusou; nada foi gravado);
 * - `unknown`: resultado NÃO confirmado (timeout, queda, resposta perdida) — pode ter sido gravado;
 * - `cancelled`: o que ainda não tinha começado foi cancelado (nada foi enviado ao banco).
 *
 * A importação puxa o extrato das APIs do Sicoob/BB (não há upload de arquivo), por isso não existe
 * um estado `uploading`: a requisição é o próprio processamento.
 */
export type ImportPhase =
  | "idle"
  | "processing"
  | "succeeded"
  | "failed"
  | "unknown"
  | "cancelled";

export type BankGenerateStatus =
  | "success"
  | "alreadyProcessed"
  | "error"
  | "unknown"
  | "cancelled";

export interface SicoobGenerateResult {
  status: BankGenerateStatus;
  message: string;
  mes: number;
  ano: number;
  diaInicial: number;
  diaFinal: number;
}

export interface BBGenerateResult {
  status: BankGenerateStatus;
  message: string;
  dataInicio: string;
  dataFim: string;
}

interface ImportSummary {
  alreadyProcessed: boolean;
  periodStart: string;
  periodEnd: string;
  totalSaved: number;
  totalDuplicatedSkipped: number;
}

type BankId = "sicoob" | "bb";

interface BankOutcome {
  status: BankGenerateStatus;
  message: string;
}

interface BankSpec {
  id: BankId;
  label: string;
  /** Referência do item no backend (`StatementImportOperationService`). */
  ref: string;
  run: (options: { operationKey: string }) => Promise<ImportSummary>;
}

export interface ExtratosState {
  /** Há importação em curso. */
  isGenerating: boolean;
  phase: ImportPhase;
  /** Banco em andamento, quando houver (progresso real: 1 de 2, 2 de 2). */
  currentBank: BankId | null;
  step: number;
  totalSteps: number;
  cancelRequested: boolean;
  /** Resultado sem confirmação aguardando verificação (bloqueia uma nova importação). */
  hasUnknown: boolean;
  sicoobResult: SicoobGenerateResult | null;
  bbResult: BBGenerateResult | null;
}

const IDLE: ExtratosState = {
  isGenerating: false,
  phase: "idle",
  currentBank: null,
  step: 0,
  totalSteps: 2,
  cancelRequested: false,
  hasUnknown: false,
  sicoobResult: null,
  bbResult: null,
};

/** Quantas vezes se reenvia, com a MESMA chave, uma importação que o servidor não chegou a iniciar. */
const MAX_SAFE_RESENDS = 2;

function summaryMessage(
  alreadyProcessed: boolean,
  periodStart: string,
  periodEnd: string,
  totalSaved: number,
  totalDuplicatedSkipped: number,
) {
  return alreadyProcessed
    ? `Período já processado (${periodStart} a ${periodEnd}).`
    : `${totalSaved} lançamento(s) novo(s) salvo(s) (${totalDuplicatedSkipped} já existiam).`;
}

function successOutcome(summary: ImportSummary): BankOutcome {
  return {
    status: summary.alreadyProcessed ? "alreadyProcessed" : "success",
    message: summaryMessage(
      summary.alreadyProcessed,
      summary.periodStart,
      summary.periodEnd,
      summary.totalSaved,
      summary.totalDuplicatedSkipped,
    ),
  };
}

const unknownOutcome = (label: string): BankOutcome => ({
  status: "unknown",
  message: `Não foi possível confirmar a importação do ${label}. Ela pode ter sido concluída: verifique antes de gerar novamente.`,
});

/** Traduz o item persistido no servidor para o resultado do banco. */
function outcomeFromItem(item: OperationItem, label: string): BankOutcome {
  switch (item.status) {
    case "SUCCEEDED": {
      const detail = item.detail as Partial<ImportSummary> | null;
      return detail && typeof detail.periodStart === "string"
        ? successOutcome(detail as ImportSummary)
        : {
            status: "success",
            message: item.message ?? "Importação concluída.",
          };
    }
    case "FAILED":
      return {
        status: "error",
        message: item.message ?? `A importação do ${label} falhou.`,
      };
    case "CANCELLED":
      return {
        status: "cancelled",
        message: "Importação cancelada antes de ser iniciada.",
      };
    default:
      return unknownOutcome(label);
  }
}

/** Fase geral a partir do resultado de cada banco (incerto vence; depois sucesso; falha; cancelado). */
function phaseOf(outcomes: BankOutcome[]): ImportPhase {
  if (outcomes.some((o) => o.status === "unknown")) return "unknown";
  if (
    outcomes.some(
      (o) => o.status === "success" || o.status === "alreadyProcessed",
    )
  ) {
    return "succeeded";
  }
  if (outcomes.some((o) => o.status === "error")) return "failed";
  if (outcomes.some((o) => o.status === "cancelled")) return "cancelled";
  return "idle";
}

export interface UseStatementImportOptions {
  /** Esperas entre consultas de status (testes usam valores pequenos). */
  resolveDelaysMs?: number[];
}

export function useStatementImport(options: UseStatementImportOptions = {}) {
  const [extratos, setExtratos] = useState<ExtratosState>(IDLE);

  const runningRef = useRef(false);
  const runIdRef = useRef(0);
  const keyRef = useRef<string | null>(null);
  const stopRef = useRef<AbortController | null>(null);
  const cancelRef = useRef(false);
  const unknownRef = useRef<{
    operationKey: string;
    banks: Array<{ spec: BankSpec; outcome: BankOutcome }>;
  } | null>(null);
  const delays = options.resolveDelaysMs ?? DEFAULT_RESOLVE_DELAYS_MS;

  /** Um banco, com idempotência: nunca gera chave nova e nunca reenvia um resultado incerto. */
  const runBank = useCallback(
    async (spec: BankSpec, operationKey: string): Promise<BankOutcome> => {
      const resolve = async (): Promise<BankOutcome | "resend"> => {
        const resolution = await resolveItem(operationKey, spec.ref, {
          delaysMs: delays,
        });
        if (resolution.kind === "settled") {
          return outcomeFromItem(resolution.item, spec.label);
        }
        return resolution.kind === "notStarted"
          ? "resend"
          : unknownOutcome(spec.label);
      };

      for (let attempt = 0; ; attempt++) {
        let next: BankOutcome | "resend";
        try {
          return successOutcome(await spec.run({ operationKey }));
        } catch (error) {
          if (isApiError(error)) {
            if (
              error.code === "OPERATION_IN_PROGRESS" ||
              isGatewayFailure(error)
            ) {
              next = await resolve();
            } else if (error.code === "OPERATION_RESULT_UNKNOWN") {
              return unknownOutcome(spec.label);
            } else if (error.code === "OPERATION_CANCELLED") {
              return {
                status: "cancelled",
                message: "Importação cancelada antes de ser iniciada.",
              };
            } else {
              // Recusa de aplicação: o backend respondeu que NÃO importou.
              return { status: "error", message: error.message };
            }
          } else if (isOutcomeUncertain(error)) {
            // Resposta perdida (timeout/rede): pergunta ao servidor o que aconteceu.
            next = await resolve();
          } else {
            return { status: "error", message: getErrorMessage(error) };
          }
        }
        if (next !== "resend") return next;
        if (attempt >= MAX_SAFE_RESENDS) return unknownOutcome(spec.label);
      }
    },
    [delays],
  );

  const buildSpecs = (startDate: string, endDate: string) => {
    const [startYearStr, startMonthStr] = startDate.split("-");
    const ano = Number(startYearStr);
    const mes = Number(startMonthStr);
    const diaInicial = Number(startDate.split("-")[2]);
    const diaFinal = Number(endDate.split("-")[2]);
    const sicoob: BankSpec = {
      id: "sicoob",
      label: "Sicoob",
      ref: `sicoob:${ano}-${mes}:${diaInicial}-${diaFinal}`,
      run: ({ operationKey }) =>
        statementApiService.importSicoob(mes, ano, diaInicial, diaFinal, {
          operationKey,
        }),
    };
    const bb: BankSpec = {
      id: "bb",
      label: "BB",
      ref: `bb:${startDate}:${endDate}`,
      run: ({ operationKey }) =>
        statementApiService.importBB(startDate, endDate, { operationKey }),
    };
    return { sicoob, bb, mes, ano, diaInicial, diaFinal };
  };

  /** `null` = ignorado (já importando, ou resultado incerto aguardando verificação). */
  const generateExtratos = async (startDate: string, endDate: string) => {
    if (runningRef.current) return null; // clique duplo
    if (unknownRef.current) return null; // verificar antes de repetir
    runningRef.current = true;
    cancelRef.current = false;
    const runId = ++runIdRef.current;
    const isCurrent = () => runId === runIdRef.current;

    const { sicoob, bb, mes, ano, diaInicial, diaFinal } = buildSpecs(
      startDate,
      endDate,
    );
    const key = newOperationKey();
    keyRef.current = key;
    const stop = new AbortController();
    stopRef.current = stop;

    setExtratos({
      ...IDLE,
      isGenerating: true,
      phase: "processing",
      currentBank: "sicoob",
      step: 1,
    });

    try {
      // Registro da operação: habilita o cancelamento do que ainda não começou. Falhar não impede
      // a importação (o backend cria a operação sob demanda).
      await operationService
        .register(key, "STATEMENT_IMPORT", [sicoob.ref, bb.ref])
        .catch(() => undefined);

      const outcomes: Array<{ spec: BankSpec; outcome: BankOutcome }> = [];
      // Sequencial (Sicoob, depois BB): é o que torna o cancelamento real — o banco que ainda não
      // começou pode ser cancelado; o que já está em andamento é aguardado.
      for (const [index, spec] of [sicoob, bb].entries()) {
        if (stop.signal.aborted) {
          outcomes.push({
            spec,
            outcome: {
              status: "cancelled",
              message: "Importação cancelada antes de ser iniciada.",
            },
          });
          continue;
        }
        if (isCurrent()) {
          setExtratos((s) => ({ ...s, currentBank: spec.id, step: index + 1 }));
        }
        outcomes.push({ spec, outcome: await runBank(spec, key) });
      }

      const [sic, bbo] = outcomes.map((o) => o.outcome);
      const sicoobResult: SicoobGenerateResult = {
        status: sic.status,
        message: sic.message,
        mes,
        ano,
        diaInicial,
        diaFinal,
      };
      const bbResult: BBGenerateResult = {
        status: bbo.status,
        message: bbo.message,
        dataInicio: startDate,
        dataFim: endDate,
      };
      const anySucceeded =
        sicoobResult.status === "success" || bbResult.status === "success";
      const hasUnknown = outcomes.some((o) => o.outcome.status === "unknown");
      unknownRef.current = hasUnknown
        ? { operationKey: key, banks: outcomes }
        : null;

      // Uma importação mais antiga NUNCA sobrescreve uma mais recente.
      if (isCurrent()) {
        setExtratos({
          isGenerating: false,
          phase: phaseOf([sic, bbo]),
          currentBank: null,
          step: 2,
          totalSteps: 2,
          cancelRequested: cancelRef.current,
          hasUnknown,
          sicoobResult,
          bbResult,
        });
      }
      return { sicoobResult, bbResult, anySucceeded };
    } finally {
      runningRef.current = false;
    }
  };

  /**
   * Cancela o que ainda NÃO começou (o banco em andamento é aguardado: o servidor não retira uma
   * importação já iniciada). Devolve se o servidor confirmou.
   */
  const cancelExtratos = useCallback(async () => {
    const key = keyRef.current;
    if (!runningRef.current || cancelRef.current || !key)
      return { confirmed: false };
    cancelRef.current = true;
    stopRef.current?.abort();
    setExtratos((s) => ({ ...s, cancelRequested: true }));
    try {
      await operationService.cancel(key);
      return { confirmed: true };
    } catch (error) {
      return { confirmed: false, error };
    }
  }, []);

  /** Consulta o estado real do que ficou sem confirmação (nunca reimporta). */
  const verifyExtratos = useCallback(async () => {
    const pending = unknownRef.current;
    if (!pending) return null;
    const status = await operationService.status(pending.operationKey);
    const banks = pending.banks.map(({ spec, outcome }) => {
      if (outcome.status !== "unknown") return { spec, outcome };
      const item = status.items.find((i) => i.recipient === spec.ref);
      if (!item || item.status === "PENDING" || item.status === "PROCESSING") {
        return { spec, outcome };
      }
      return { spec, outcome: outcomeFromItem(item, spec.label) };
    });
    const stillUnknown = banks.some((b) => b.outcome.status === "unknown");
    unknownRef.current = stillUnknown ? { ...pending, banks } : null;
    setExtratos((s) => {
      const apply = <T extends { status: BankGenerateStatus; message: string }>(
        current: T | null,
        id: BankId,
      ): T | null => {
        const found = banks.find((b) => b.spec.id === id);
        return current && found
          ? {
              ...current,
              status: found.outcome.status,
              message: found.outcome.message,
            }
          : current;
      };
      const sicoobResult = apply(s.sicoobResult, "sicoob");
      const bbResult = apply(s.bbResult, "bb");
      return {
        ...s,
        sicoobResult,
        bbResult,
        hasUnknown: stillUnknown,
        phase: phaseOf(banks.map((b) => b.outcome)),
      };
    });
    return { stillUnknown, banks: banks.map((b) => b.outcome) };
  }, []);

  /** O usuário confirma que verificou por fora: libera uma NOVA importação (nova chave). */
  const acknowledgeUnknown = useCallback(() => {
    unknownRef.current = null;
    setExtratos((s) => ({ ...s, hasUnknown: false }));
  }, []);

  const downloadSicoobPdf = async () => {
    if (!extratos.sicoobResult) return;
    const blob = await statementApiService.downloadSicoobPdf(
      extratos.sicoobResult.mes,
      extratos.sicoobResult.ano,
      extratos.sicoobResult.diaInicial,
      extratos.sicoobResult.diaFinal,
    );
    downloadBlob(
      blob,
      `extrato-sicoob_${extratos.sicoobResult.ano}${String(extratos.sicoobResult.mes).padStart(2, "0")}.pdf`,
      { mimeType: MIME_TYPES.pdf },
    );
  };

  const downloadSicoobExcel = async () => {
    if (!extratos.sicoobResult) return;
    const blob = await statementApiService.downloadSicoobExcel(
      extratos.sicoobResult.mes,
      extratos.sicoobResult.ano,
      extratos.sicoobResult.diaInicial,
      extratos.sicoobResult.diaFinal,
    );
    downloadBlob(
      blob,
      `extrato-sicoob_${extratos.sicoobResult.ano}${String(extratos.sicoobResult.mes).padStart(2, "0")}.xlsx`,
      { mimeType: MIME_TYPES.xlsx },
    );
  };

  const downloadBBPdf = async () => {
    if (!extratos.bbResult) return;
    const blob = await statementApiService.downloadBBPdf(
      extratos.bbResult.dataInicio,
      extratos.bbResult.dataFim,
    );
    downloadBlob(
      blob,
      `extrato-bb_${extratos.bbResult.dataInicio}_a_${extratos.bbResult.dataFim}.pdf`,
      { mimeType: MIME_TYPES.pdf },
    );
  };

  const downloadBBExcel = async () => {
    if (!extratos.bbResult) return;
    const blob = await statementApiService.downloadBBExcel(
      extratos.bbResult.dataInicio,
      extratos.bbResult.dataFim,
    );
    downloadBlob(
      blob,
      `extrato-bb_${extratos.bbResult.dataInicio}_a_${extratos.bbResult.dataFim}.xlsx`,
      { mimeType: MIME_TYPES.xlsx },
    );
  };

  return {
    extratos,
    generateExtratos,
    cancelExtratos,
    verifyExtratos,
    acknowledgeUnknown,
    downloadSicoobPdf,
    downloadSicoobExcel,
    downloadBBPdf,
    downloadBBExcel,
  };
}
