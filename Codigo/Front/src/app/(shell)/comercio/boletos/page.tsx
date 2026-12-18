"use client";

import {
  AlertTriangle,
  FileMinus2,
  FileSearch,
  FileText,
  ListChecks,
  Receipt,
} from "lucide-react";
import { useState } from "react";
import AnnulInvoiceModal from "@/components/modals/invoice/AnnulInvoiceModal";
import ManualCancelModal from "@/components/modals/invoice/ManualCancelModal";
import Tabs, { tabId, tabPanelId } from "@/components/ui/Tabs";
import BoletosAbertosTab from "./BoletosAbertosTab";
import ConsultarBoletoTab from "./ConsultarBoletoTab";
import NfSemBoletoTab from "./NfSemBoletoTab";

type Tab = "abertos" | "porCliente" | "nfSemBoleto";

export default function BoletosPage() {
  const [tab, setTab] = useState<Tab>("abertos");
  const [showManualCancelModal, setShowManualCancelModal] = useState(false);
  const [showAnnulModal, setShowAnnulModal] = useState(false);

  return (
    <div className="page-container flex flex-col min-h-full">
      <div className="mb-6 flex flex-wrap items-start justify-between gap-3">
        <div>
          <h1 className="page-title flex items-center gap-2">
            <Receipt className="w-7 h-7 text-primary" aria-hidden="true" />
            Cobranças
          </h1>
          <p className="text-gray-600">
            Acompanhe boletos, notas fiscais pendentes e cancelamentos de
            cobrança dos clientes.
          </p>
        </div>
        <div className="flex flex-wrap gap-2">
          <button
            type="button"
            onClick={() => setShowManualCancelModal(true)}
            className="flex items-center gap-1.5 px-3 py-2 bg-white text-red-700 border border-gray-200 rounded-lg hover:bg-red-50 hover:border-red-200 transition-colors text-sm font-medium cursor-pointer"
          >
            <AlertTriangle className="w-4 h-4" />
            Cancelamento Manual (NF)
          </button>
          <button
            type="button"
            onClick={() => setShowAnnulModal(true)}
            className="flex items-center gap-1.5 px-3 py-2 bg-white text-blue-800 border border-gray-200 rounded-lg hover:bg-blue-50 hover:border-blue-200 transition-colors text-sm font-medium cursor-pointer"
          >
            <FileMinus2 className="w-4 h-4" />
            Anular NF (destinatário errado)
          </button>
        </div>
      </div>

      <ManualCancelModal
        open={showManualCancelModal}
        onClose={() => setShowManualCancelModal(false)}
      />
      <AnnulInvoiceModal
        open={showAnnulModal}
        onClose={() => setShowAnnulModal(false)}
      />

      <Tabs
        label="Seções de cobranças"
        idPrefix="boletos"
        value={tab}
        onChange={setTab}
        items={[
          {
            id: "abertos",
            label: "Boletos em Aberto",
            icon: <ListChecks className="w-5 h-5" />,
          },
          {
            id: "porCliente",
            label: "Consultar Boleto",
            icon: <FileSearch className="w-5 h-5" />,
          },
          {
            id: "nfSemBoleto",
            label: "NF sem Boleto",
            icon: <FileText className="w-5 h-5" />,
          },
        ]}
      />

      <div className="bg-white rounded-b-lg rounded-tr-lg shadow-sm p-6 flex-1">
        <div
          role="tabpanel"
          id={tabPanelId("boletos", "abertos")}
          aria-labelledby={tabId("boletos", "abertos")}
          className={tab === "abertos" ? undefined : "hidden"}
        >
          <BoletosAbertosTab />
        </div>
        <div
          role="tabpanel"
          id={tabPanelId("boletos", "porCliente")}
          aria-labelledby={tabId("boletos", "porCliente")}
          className={tab === "porCliente" ? undefined : "hidden"}
        >
          <ConsultarBoletoTab />
        </div>
        <div
          role="tabpanel"
          id={tabPanelId("boletos", "nfSemBoleto")}
          aria-labelledby={tabId("boletos", "nfSemBoleto")}
          className={tab === "nfSemBoleto" ? undefined : "hidden"}
        >
          <NfSemBoletoTab />
        </div>
      </div>
    </div>
  );
}
