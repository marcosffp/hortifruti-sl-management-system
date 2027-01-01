"use client";

import { Code, Download, FileText, Printer, Receipt, X } from "lucide-react";
import { useEffect, useState } from "react";
import Tabs, { tabId, tabPanelId } from "@/components/ui/Tabs";
import { downloadBlob, printInNewWindow } from "@/utils/common/fileDownload";
import { logError } from "@/utils/common/logger";
import { showError, showSuccess } from "@/utils/common/toastUtils";

interface ShowInvoiceAndBilletModalProps {
  isOpen: boolean;
  onClose: () => void;
  danfeBlob: Blob;
  xmlBlob: Blob;
  billetBlob: Blob;
  scoreNumber?: string | number | null;
  invoiceNumber?: string;
  billetNumber?: string;
}

type Tab = "danfe" | "billet";

export default function ShowInvoiceAndBilletModal({
  isOpen,
  onClose,
  danfeBlob,
  xmlBlob,
  billetBlob,
  scoreNumber,
  invoiceNumber,
  billetNumber,
}: ShowInvoiceAndBilletModalProps) {
  const [tab, setTab] = useState<Tab>("danfe");
  const [danfeUrl, setDanfeUrl] = useState<string>("");
  const [billetUrl, setBilletUrl] = useState<string>("");

  useEffect(() => {
    if (!isOpen) return;

    const urls = [danfeBlob, billetBlob].map((blob) =>
      URL.createObjectURL(blob),
    );
    setDanfeUrl(urls[0]);
    setBilletUrl(urls[1]);

    return () => {
      urls.forEach((url) => {
        URL.revokeObjectURL(url);
      });
    };
  }, [danfeBlob, billetBlob, isOpen]);

  if (!isOpen) return null;

  const saveAndNotify = (
    blob: Blob,
    fileName: string,
    successMessage: string,
  ) => {
    try {
      downloadBlob(blob, fileName);
      showSuccess(successMessage);
    } catch (error) {
      showError(`Erro ao baixar ${fileName}`);
      logError("Erro em ShowInvoiceAndBilletModal:", error);
    }
  };

  const handlePrint = () => {
    const url = tab === "danfe" ? danfeUrl : billetUrl;
    try {
      if (!printInNewWindow(url)) {
        showError(
          "O navegador bloqueou a janela de impressão. Permita pop-ups e tente novamente.",
        );
      }
    } catch (error) {
      showError("Erro ao imprimir o documento");
      logError("Erro em ShowInvoiceAndBilletModal:", error);
    }
  };

  const currentUrl = tab === "danfe" ? danfeUrl : billetUrl;

  return (
    <div className="fixed inset-0 bg-black/50 flex items-center justify-center z-50 p-4">
      <div className="bg-white rounded-lg shadow-xl w-full max-w-5xl max-h-[90dvh] overflow-hidden flex flex-col">
        <div className="flex justify-between items-center p-6 border-b border-gray-300">
          <div>
            <h2 className="text-xl font-semibold">
              NF + Boleto - Agrupamento {scoreNumber || ""}
            </h2>
            <p className="text-sm text-gray-500 mt-1">
              {invoiceNumber && <>NF nº {invoiceNumber}</>}
              {invoiceNumber && billetNumber && " · "}
              {billetNumber && <>Boleto {billetNumber}</>}
            </p>
          </div>
          <button
            aria-label="Fechar"
            type="button"
            onClick={onClose}
            className="p-2 hover:bg-gray-100 rounded-lg transition-colors"
          >
            <X className="w-5 h-5" />
          </button>
        </div>

        <Tabs
          variant="pill"
          label="Documento exibido"
          idPrefix="nf-boleto"
          value={tab}
          onChange={setTab}
          items={[
            {
              id: "danfe",
              label: "DANFE (NF)",
              icon: <FileText className="w-4 h-4" />,
            },
            {
              id: "billet",
              label: "Boleto",
              icon: <Receipt className="w-4 h-4" />,
            },
          ]}
        />

        <div
          role="tabpanel"
          id={tabPanelId("nf-boleto", tab)}
          aria-labelledby={tabId("nf-boleto", tab)}
          className="flex-1 overflow-auto p-6"
        >
          {currentUrl ? (
            <iframe
              src={currentUrl}
              className="w-full h-full min-h-[600px] border border-gray-300 rounded"
              title={tab === "danfe" ? "DANFE PDF" : "Boleto PDF"}
            />
          ) : (
            <div className="flex items-center justify-center h-full">
              <p className="text-gray-500">Carregando documento...</p>
            </div>
          )}
        </div>

        <div className="flex flex-wrap justify-end gap-3 p-6 border-t border-gray-300">
          <button
            type="button"
            onClick={handlePrint}
            className="flex items-center gap-2 px-4 py-2 bg-blue-800 text-white rounded-lg hover:bg-blue-900 transition-colors cursor-pointer"
          >
            <Printer className="w-4 h-4" />
            Imprimir
          </button>
          <button
            type="button"
            onClick={() =>
              saveAndNotify(
                danfeBlob,
                `NF-${invoiceNumber || scoreNumber}.pdf`,
                "DANFE baixado com sucesso",
              )
            }
            className="flex items-center gap-2 px-4 py-2 bg-[var(--primary)] text-white rounded-lg hover:bg-[var(--primary-dark)] transition-colors cursor-pointer"
          >
            <Download className="w-4 h-4" />
            Baixar DANFE
          </button>
          <button
            type="button"
            onClick={() =>
              saveAndNotify(
                xmlBlob,
                `NF-${invoiceNumber || scoreNumber}.xml`,
                "XML baixado com sucesso",
              )
            }
            className="flex items-center gap-2 px-4 py-2 bg-[var(--primary)] text-white rounded-lg hover:bg-[var(--primary-dark)] transition-colors cursor-pointer"
          >
            <Code className="w-4 h-4" />
            Baixar XML
          </button>
          <button
            type="button"
            onClick={() =>
              saveAndNotify(
                billetBlob,
                `BOL-${billetNumber || scoreNumber}.pdf`,
                "Boleto baixado com sucesso",
              )
            }
            className="flex items-center gap-2 px-4 py-2 bg-[var(--primary)] text-white rounded-lg hover:bg-[var(--primary-dark)] transition-colors cursor-pointer"
          >
            <Download className="w-4 h-4" />
            Baixar Boleto
          </button>
          <button
            type="button"
            onClick={onClose}
            className="px-4 py-2 bg-gray-200 text-gray-700 rounded-lg hover:bg-gray-300 transition-colors cursor-pointer"
          >
            Fechar
          </button>
        </div>
      </div>
    </div>
  );
}
