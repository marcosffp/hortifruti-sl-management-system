"use client";

import {
  AlertCircle,
  AlertTriangle,
  CheckCircle2,
  Download,
  Info,
  MinusCircle,
} from "lucide-react";
import Button from "@/components/ui/Button";
import type { BankGenerateStatus } from "@/hooks/finance/useStatementImport";

interface StatementResultCardProps {
  title: string;
  status: BankGenerateStatus;
  message: string;
  onDownloadPdf: () => void;
  onDownloadExcel: () => void;
}

const TONE: Record<BankGenerateStatus, { box: string; label: string }> = {
  success: {
    box: "border-green-200 bg-green-50",
    label: "Importação concluída",
  },
  alreadyProcessed: {
    box: "border-blue-200 bg-blue-50",
    label: "Período já processado",
  },
  error: { box: "border-red-200 bg-red-50", label: "Falha confirmada" },
  unknown: {
    box: "border-amber-300 bg-amber-50",
    label: "Resultado em verificação",
  },
  cancelled: { box: "border-gray-300 bg-gray-50", label: "Cancelada" },
};

function Icon({ status }: { status: BankGenerateStatus }) {
  const common = { size: 18, "aria-hidden": true } as const;
  switch (status) {
    case "error":
      return <AlertCircle className="text-red-500" {...common} />;
    case "alreadyProcessed":
      return <Info className="text-blue-500" {...common} />;
    case "unknown":
      return <AlertTriangle className="text-amber-600" {...common} />;
    case "cancelled":
      return <MinusCircle className="text-gray-500" {...common} />;
    default:
      return <CheckCircle2 className="text-green-500" {...common} />;
  }
}

/**
 * Resultado da importação de UM banco. O estado é dito pelo nome: "falha confirmada" (nada foi
 * gravado), "em verificação" (pode ter sido gravado) e "cancelada" (nada foi enviado ao banco) são
 * coisas diferentes e nunca compartilham a mesma cor ou texto. Só o que tem extrato oferece download.
 */
export default function StatementResultCard({
  title,
  status,
  message,
  onDownloadPdf,
  onDownloadExcel,
}: StatementResultCardProps) {
  const tone = TONE[status];
  const hasStatement = status === "success" || status === "alreadyProcessed";
  return (
    <div className={`rounded-lg border p-4 ${tone.box}`} data-status={status}>
      <div className="flex items-center gap-2 mb-1">
        <Icon status={status} />
        <span className="font-medium text-gray-800">{title}</span>
        <span className="text-xs text-gray-500">· {tone.label}</span>
      </div>
      <p role="status" className="text-sm text-gray-600">
        {message}
      </p>
      {hasStatement && (
        <div className="flex gap-2 mt-3">
          <Button
            variant="outline"
            size="sm"
            onClick={onDownloadPdf}
            icon={<Download size={16} />}
          >
            Baixar PDF
          </Button>
          <Button
            variant="outline"
            size="sm"
            onClick={onDownloadExcel}
            icon={<Download size={16} />}
          >
            Baixar Excel
          </Button>
        </div>
      )}
    </div>
  );
}
