"use client";

import { AlertTriangle, Loader2 } from "lucide-react";
import type {
  PendingVerification,
  SendProgress,
} from "@/hooks/operation/useBulkSendOperation";

interface BulkSendStatusProps {
  sending: boolean;
  progress: SendProgress;
  cancelRequested: boolean;
  onCancel: () => void;
  /** Mostrar o botão de cancelar (um destinatário único não tem o que cancelar). */
  cancellable?: boolean;
  pending: PendingVerification | null;
  verifying: boolean;
  onVerify: () => void;
  onAcknowledge: () => void;
  nameOf?: (recipient: string, clientId?: number) => string;
}

/**
 * Estado de um envio em andamento ou com resultado incerto.
 *
 * - Enviando: progresso REAL (o que já foi concluído) e "Cancelar envio". Cancelar só impede os
 *   destinatários ainda não processados; o que já saiu não pode ser retirado, e a tela só encerra
 *   depois que o envio em curso termina e o backend confirma.
 * - Incerto: não é sucesso nem falha. Pede verificação e NÃO oferece "tentar de novo": o único
 *   caminho para um novo envio é verificar o estado ou confirmar que verificou por fora.
 */
export default function BulkSendStatus({
  sending,
  progress,
  cancelRequested,
  onCancel,
  cancellable = true,
  pending,
  verifying,
  onVerify,
  onAcknowledge,
  nameOf = (recipient) => recipient,
}: BulkSendStatusProps) {
  if (sending) {
    const percent =
      progress.total > 0
        ? Math.round((progress.processed / progress.total) * 100)
        : 0;
    return (
      <section
        aria-label="Andamento do envio"
        className="mt-4 rounded-lg border border-blue-200 bg-blue-50 p-4"
      >
        <div className="flex items-center gap-2 text-blue-900">
          <Loader2 className="animate-spin" size={18} aria-hidden="true" />
          <p role="status" aria-live="polite" className="font-medium">
            {cancelRequested
              ? "Cancelando… aguardando o envio em andamento terminar"
              : `Enviando… ${progress.processed} de ${progress.total} concluído(s)`}
          </p>
        </div>
        <div
          role="progressbar"
          aria-label="Progresso do envio"
          aria-valuemin={0}
          aria-valuemax={progress.total}
          aria-valuenow={progress.processed}
          className="mt-3 h-2 w-full overflow-hidden rounded bg-blue-100"
        >
          <div
            className="h-full bg-blue-600 transition-all"
            style={{ width: `${percent}%` }}
          />
        </div>
        <p className="mt-2 text-sm text-blue-900">
          Enviados: {progress.sent} · Falhas confirmadas: {progress.failed} ·
          Sem confirmação: {progress.uncertain} · Não enviados:{" "}
          {progress.notAttempted}
        </p>
        {cancellable && (
          <div className="mt-3 flex flex-wrap items-center gap-3">
            <button
              type="button"
              onClick={onCancel}
              disabled={cancelRequested}
              className="rounded-md border border-blue-300 bg-white px-3 py-1.5 text-sm font-medium text-blue-900 hover:bg-blue-100 disabled:cursor-not-allowed disabled:opacity-60"
            >
              {cancelRequested ? "Cancelando…" : "Cancelar envio"}
            </button>
            <span className="text-xs text-blue-800">
              Mensagens já enviadas não podem ser retiradas.
            </span>
          </div>
        )}
      </section>
    );
  }

  if (pending) {
    const uncertain = pending.results.filter((r) => r.outcome === "uncertain");
    return (
      <section
        aria-label="Resultado sem confirmação"
        className="mt-4 rounded-lg border border-amber-300 bg-amber-50 p-4"
      >
        <div className="flex items-start gap-2 text-amber-900">
          <AlertTriangle
            size={18}
            className="mt-0.5 shrink-0"
            aria-hidden="true"
          />
          <div>
            <p role="status" aria-live="polite" className="font-medium">
              Resultado em verificação: não foi possível confirmar o envio para{" "}
              {uncertain.map((r) => nameOf(r.recipient, r.clientId)).join(", ")}
              .
            </p>
            <p className="mt-1 text-sm">
              A mensagem pode ter sido entregue. Verifique o estado antes de
              enviar novamente, para não duplicar.
            </p>
          </div>
        </div>
        <div className="mt-3 flex flex-wrap gap-3">
          <button
            type="button"
            onClick={onVerify}
            disabled={verifying}
            className="rounded-md bg-amber-600 px-3 py-1.5 text-sm font-medium text-white hover:bg-amber-700 disabled:cursor-not-allowed disabled:opacity-60"
          >
            {verifying ? "Verificando…" : "Verificar status"}
          </button>
          <button
            type="button"
            onClick={onAcknowledge}
            disabled={verifying}
            className="rounded-md border border-amber-400 bg-white px-3 py-1.5 text-sm font-medium text-amber-900 hover:bg-amber-100 disabled:opacity-60"
          >
            Já verifiquei, permitir novo envio
          </button>
        </div>
      </section>
    );
  }

  return null;
}
