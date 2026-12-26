"use client";

import { Download, FileMinus2, X } from "lucide-react";
import { useEffect, useState } from "react";
import { useInvoice } from "@/hooks/invoice/useInvoice";
import { invoiceService } from "@/services/invoice/invoiceService";
import type {
  AnnulmentResponse,
  AnnulmentStatus,
} from "@/types/invoice/invoiceType";
import { downloadBlob } from "@/utils/common/fileDownload";
import { showError, showSuccess } from "@/utils/common/toastUtils";
import ConfirmDeleteModal from "../common/ConfirmDeleteModal";

interface AnnulInvoiceModalProps {
  open: boolean;
  onClose: () => void;
}

const POLL_INTERVAL_MS = 5000;
const MAX_POLLS = 60;

const STATUS_LABEL: Record<AnnulmentStatus, string> = {
  PROCESSING: "Aguardando autorização da Sefaz...",
  AUTHORIZED: "Autorizada",
  REJECTED: "Rejeitada",
  CANCELLED: "Cancelada",
};

const STATUS_STYLE: Record<AnnulmentStatus, string> = {
  PROCESSING: "bg-yellow-50 border-yellow-200 text-yellow-800",
  AUTHORIZED: "bg-green-50 border-green-200 text-green-800",
  REJECTED: "bg-red-50 border-red-200 text-red-800",
  CANCELLED: "bg-gray-50 border-gray-200 text-gray-700",
};

export default function AnnulInvoiceModal({
  open,
  onClose,
}: AnnulInvoiceModalProps) {
  const { annulInvoice, getDanfe, getXml } = useInvoice();

  const [invoiceRef, setInvoiceRef] = useState("");
  const [submitting, setSubmitting] = useState(false);
  const [showConfirmModal, setShowConfirmModal] = useState(false);
  const [result, setResult] = useState<AnnulmentResponse | null>(null);

  const annulmentRef = result?.annulmentRef;
  const processing = result?.status === "PROCESSING";

  // Enquanto a Sefaz não decide, consulta o status a cada poucos segundos.
  useEffect(() => {
    if (!open || !annulmentRef || !processing) return;
    let polls = 0;
    const timer = setInterval(async () => {
      polls += 1;
      try {
        const updated = await invoiceService.getAnnulment(annulmentRef);
        setResult(updated);
        if (updated.status === "AUTHORIZED") {
          showSuccess(
            "NF-e de anulação autorizada e salva para o relatório fiscal.",
          );
        }
        if (updated.status !== "PROCESSING" || polls >= MAX_POLLS) {
          clearInterval(timer);
        }
      } catch {
        if (polls >= MAX_POLLS) clearInterval(timer);
      }
    }, POLL_INTERVAL_MS);
    return () => clearInterval(timer);
  }, [open, annulmentRef, processing]);

  if (!open) return null;

  const handleClose = () => {
    setInvoiceRef("");
    setResult(null);
    onClose();
  };

  const handleDownload = async (kind: "pdf" | "xml") => {
    if (!result) return;
    try {
      const blob =
        kind === "pdf"
          ? await getDanfe(result.annulmentRef)
          : await getXml(result.annulmentRef);
      downloadBlob(
        blob,
        `NF-${result.annulmentNumber ?? result.annulmentRef}.${kind}`,
      );
    } catch {
      showError(
        kind === "pdf"
          ? "Erro ao baixar o DANFE. Tente novamente em instantes."
          : "Erro ao baixar o XML. Tente novamente em instantes.",
      );
    }
  };

  const handleAnnul = async () => {
    setShowConfirmModal(false);
    setSubmitting(true);
    try {
      setResult(await annulInvoice(invoiceRef.trim()));
    } catch (error) {
      showError(
        error instanceof Error
          ? error.message
          : "Erro ao emitir NF-e de anulação",
      );
    } finally {
      setSubmitting(false);
    }
  };

  return (
    <>
      <div className="fixed inset-0 z-50 flex items-center justify-center bg-black/50 p-4">
        <div className="bg-white rounded-lg shadow-xl w-full max-w-lg max-h-[90vh] overflow-auto">
          <div className="sticky top-0 bg-white border-b border-gray-300 p-6 flex justify-between items-center">
            <div>
              <h2 className="text-xl font-semibold">
                Anulação de NF-e (destinatário incorreto)
              </h2>
              <p className="text-sm text-gray-500 mt-1">
                Emite uma NF-e de entrada que anula os efeitos fiscais de uma
                nota de venda emitida com o destinatário errado.
              </p>
            </div>
            <button
              aria-label="Fechar"
              type="button"
              onClick={handleClose}
              className="p-2 hover:bg-gray-100 rounded-lg transition-colors"
            >
              <X className="w-5 h-5" />
            </button>
          </div>

          <div className="p-6 space-y-4">
            <div className="border border-gray-200 rounded-lg p-4">
              <div className="flex items-center gap-2 mb-3">
                <FileMinus2 className="w-5 h-5 text-gray-600" />
                <h3 className="font-semibold">NF-e original</h3>
              </div>

              <label
                htmlFor="annul-invoice-ref"
                className="block text-sm font-medium text-gray-700 mb-1"
              >
                Referência (ref) da Nota Fiscal de venda *
              </label>
              <input
                id="annul-invoice-ref"
                type="text"
                value={invoiceRef}
                onChange={(e) => setInvoiceRef(e.target.value)}
                disabled={processing}
                placeholder="Digite o id/ref da nota fiscal original"
                className="w-full border border-gray-300 rounded px-3 py-2 focus:outline-none focus:ring-2 focus:ring-blue-500 mb-4 disabled:bg-gray-100"
              />

              <div className="flex justify-end">
                <button
                  type="button"
                  onClick={() => setShowConfirmModal(true)}
                  disabled={submitting || processing || !invoiceRef.trim()}
                  className="flex items-center gap-2 px-4 py-2 bg-blue-800 text-white rounded-lg hover:bg-blue-900 transition-colors disabled:opacity-50 disabled:cursor-not-allowed"
                >
                  <FileMinus2 className="w-4 h-4" />
                  {submitting ? "Emitindo..." : "Emitir NF-e de anulação"}
                </button>
              </div>
            </div>

            {result && (
              <div
                className={`border rounded-lg p-4 text-sm space-y-1 ${STATUS_STYLE[result.status]}`}
              >
                <p className="font-semibold">
                  NF-e de anulação: {STATUS_LABEL[result.status]}
                </p>
                <p>
                  Anula a NF-e nº {result.originalNumber}
                  {result.annulmentNumber
                    ? ` — nova NF-e de entrada nº ${result.annulmentNumber}`
                    : ""}
                </p>
                {result.annulmentAccessKey && (
                  <p className="break-all">
                    Chave: {result.annulmentAccessKey}
                  </p>
                )}
                {result.sefazMessage && (
                  <p>
                    Sefaz
                    {result.sefazStatus ? ` (${result.sefazStatus})` : ""}:{" "}
                    {result.sefazMessage}
                  </p>
                )}
                {result.status === "AUTHORIZED" && (
                  <>
                    <p>
                      XML e DANFE salvos — a nota aparece em "Consulta de XMLs"
                      e entra no relatório fiscal do período.
                    </p>
                    <div className="flex flex-wrap gap-2 pt-2">
                      <button
                        type="button"
                        onClick={() => handleDownload("pdf")}
                        className="inline-flex items-center gap-1.5 px-3 py-1.5 bg-green-700 text-white rounded-lg hover:bg-green-800 transition-colors text-xs font-medium"
                      >
                        <Download className="w-3.5 h-3.5" />
                        Baixar DANFE (PDF)
                      </button>
                      <button
                        type="button"
                        onClick={() => handleDownload("xml")}
                        className="inline-flex items-center gap-1.5 px-3 py-1.5 bg-white text-green-800 border border-green-300 rounded-lg hover:bg-green-100 transition-colors text-xs font-medium"
                      >
                        <Download className="w-3.5 h-3.5" />
                        Baixar XML
                      </button>
                    </div>
                  </>
                )}
                {result.status === "REJECTED" && (
                  <p>Corrija o problema e emita novamente a mesma nota.</p>
                )}
              </div>
            )}
          </div>
        </div>
      </div>

      <ConfirmDeleteModal
        open={showConfirmModal}
        onClose={() => setShowConfirmModal(false)}
        onConfirm={handleAnnul}
        title={`Emitir NF-e de ENTRADA para anular a nota fiscal de referência "${invoiceRef.trim()}"? A nota é enviada à Sefaz pela Focus NFe e não pode ser desfeita. A nota original não é alterada.`}
      />
    </>
  );
}
