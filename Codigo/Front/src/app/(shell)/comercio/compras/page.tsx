"use client";

import {
  AlertTriangle,
  ExternalLink,
  FileMinus2,
  FileText,
  Package,
} from "lucide-react";
import { useSearchParams } from "next/navigation";
import { useEffect, useState } from "react";
import RoleGuard from "@/components/auth/RoleGuard";
import AnnulInvoiceModal from "@/components/modals/invoice/AnnulInvoiceModal";
import ManualCancelModal from "@/components/modals/invoice/ManualCancelModal";
import ClientSelector from "@/components/modules/purchase/ClientSelector";
import ClientSummaryCards from "@/components/modules/purchase/ClientSummaryCards";
import CombinedScoresCards from "@/components/modules/purchase/CombinedScoresCards";
import EnhancedUploadNotes from "@/components/modules/purchase/EnhancedUploadNotes";
import NotasPendentesFila from "@/components/modules/purchase/NotasPendentesFila";
import PurchaseFilesTable from "@/components/modules/purchase/tables/PurchaseFilesTable";
import Tabs, { tabId, tabPanelId } from "@/components/ui/Tabs";
import { clientService } from "@/services/purchase/clientService";
import type { ClientSelectionInfo } from "@/types/purchase/clientType";
import { logError } from "@/utils/common/logger";

export default function PurchasesPage() {
  const searchParams = useSearchParams();
  const [selectedClient, setSelectedClient] =
    useState<ClientSelectionInfo | null>(null);
  const [refreshKey, setRefreshKey] = useState(0);
  const [tab, setTab] = useState<"purchaseFiles" | "grouped">("purchaseFiles");
  const [showManualCancelModal, setShowManualCancelModal] = useState(false);
  const [showAnnulModal, setShowAnnulModal] = useState(false);

  const handleUploadSuccess = () => {
    setRefreshKey((prev) => prev + 1);
  };

  // Permite chegar direto no agrupamento de um cliente via link (ex: vindo da tela de Boletos)
  useEffect(() => {
    const clientIdParam = searchParams?.get("clientId");
    const tabParam = searchParams?.get("tab");

    if (tabParam === "grouped") {
      setTab("grouped");
    }

    if (!clientIdParam) return;
    const clientId = Number(clientIdParam);
    if (Number.isNaN(clientId)) return;

    clientService
      .getClientById(clientId)
      .then((client) => {
        setSelectedClient({
          clientId: client.id,
          clientName: client.clientName,
          nickname: client.nickname,
        });
      })
      .catch((error) => {
        logError("Erro ao carregar cliente a partir do link:", error);
      });
  }, [searchParams]);

  return (
    <RoleGuard roles={["MANAGER", "EMPLOYEE"]}>
      <div className="page-container flex flex-col min-h-full">
        <div className="mb-8 flex flex-wrap items-start justify-between gap-6">
          <div>
            <h1 className="page-title">Gerenciamento de Compras</h1>
            <p className="text-gray-600">
              Analise as compras agrupadas por semana, mês ou intervalo
              personalizado para facilitar a análise temporal
            </p>
          </div>
          <div className="flex flex-wrap items-center justify-end gap-2">
            <button
              type="button"
              onClick={() =>
                window.open(
                  process.env.NEXT_PUBLIC_LINK_PLANILHA_NOTINHAS ||
                    "https://docs.google.com/spreadsheets/d/1urqNj0ccGktQn_EvYnow-CIqCuWudSSYEtsfEcFOTKQ/edit?gid=516854495#gid=516854495",
                  "_blank",
                  "noopener,noreferrer",
                )
              }
              className="flex items-center gap-1.5 px-3 py-2 bg-white text-gray-700 border border-gray-200 rounded-lg hover:bg-gray-50 hover:border-gray-300 transition-colors text-sm font-medium cursor-pointer"
            >
              <ExternalLink className="w-4 h-4 text-blue-800/80" />
              Planilha de Preenchimento
            </button>
            <button
              type="button"
              onClick={() =>
                window.open(
                  process.env.NEXT_PUBLIC_LINK_PLANILHA_LISTAS_MAIORES || "#",
                  "_blank",
                  "noopener,noreferrer",
                )
              }
              className="flex items-center gap-1.5 px-3 py-2 bg-white text-gray-700 border border-gray-200 rounded-lg hover:bg-gray-50 hover:border-gray-300 transition-colors text-sm font-medium cursor-pointer"
            >
              <ExternalLink className="w-4 h-4 text-blue-800/80" />
              Planilha de Listas Maiores
            </button>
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

        <div className="flex flex-wrap gap-6 mb-8 h-fit">
          <div className="bg-white rounded-lg shadow-sm p-4 flex-1">
            <ClientSelector onClientSelect={setSelectedClient} />
          </div>
          <EnhancedUploadNotes
            clientId={selectedClient?.clientId}
            onUploadSuccess={handleUploadSuccess}
          />
        </div>

        <div className="mb-8">
          <NotasPendentesFila />
        </div>

        <ClientSummaryCards
          clientId={selectedClient?.clientId}
          refreshKey={refreshKey}
        />

        <div className="mt-8">
          <Tabs
            label="Seções de compras"
            idPrefix="compras"
            value={tab}
            onChange={setTab}
            items={[
              {
                id: "purchaseFiles",
                label: "Arquivos de Compra",
                shortLabel: "Arquivos",
                icon: <FileText className="w-5 h-5" />,
              },
              {
                id: "grouped",
                label: "Produtos Agrupados",
                shortLabel: "Agrupados",
                icon: <Package className="w-5 h-5" />,
              },
            ]}
          />
          <div
            role="tabpanel"
            id={tabPanelId("compras", tab)}
            aria-labelledby={tabId("compras", tab)}
            className="bg-white rounded-b-lg shadow-sm p-4 overflow-x-auto"
          >
            {tab === "purchaseFiles" && (
              <div>
                <PurchaseFilesTable
                  clientId={selectedClient?.clientId}
                  refreshKey={refreshKey}
                  onGroupingCreated={() => {
                    handleUploadSuccess();
                    setTab("grouped");
                  }}
                />
              </div>
            )}
            {tab === "grouped" && (
              <CombinedScoresCards
                clientId={selectedClient?.clientId}
                refreshKey={refreshKey}
              />
            )}
          </div>
        </div>
      </div>
    </RoleGuard>
  );
}
