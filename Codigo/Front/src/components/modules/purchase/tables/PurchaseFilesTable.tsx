"use client";

import { CalendarDays, Plus } from "lucide-react";
import {
  Fragment,
  useCallback,
  useEffect,
  useMemo,
  useRef,
  useState,
} from "react";
import ConfirmDeleteModal from "@/components/modals/common/ConfirmDeleteModal";
import InvoiceProductsModal from "@/components/modals/invoice/InvoiceProductsModal";
import BatchChangeDateModal from "@/components/modals/purchase/BatchChangeDateModal";
import CreateManualPurchaseModal from "@/components/modals/purchase/CreateManualPurchaseModal";
import CriarAgrupamentoModal from "@/components/modals/purchase/CriarAgrupamentoModal";
import { usePurchase } from "@/hooks/purchase/usePurchase";
import type { PurchaseType } from "@/types/purchase/purchaseType";
import { formatWallClockBR, toCivilDate } from "@/utils/common/dateUtils";
import { logError } from "@/utils/common/logger";
import { showError, showInfo, showSuccess } from "@/utils/common/toastUtils";
import {
  PurchaseFileCard,
  PurchaseFileTableRow,
} from "./purchase-files-table/PurchaseFileRows";

interface PurchaseFilesTableProps {
  clientId?: number;
  refreshKey?: number;
  onGroupingCreated?: () => void;
}

// Função pura (não usa estado do componente): fica fora dele para não ser dependência do useMemo.
// `purchaseDate` é hora de parede de Brasília (LocalDateTime): o dia é a própria parte da data.
const dayKey = (dateString: string) => toCivilDate(dateString) ?? dateString;

export default function PurchaseFilesTable({
  clientId,
  refreshKey,
  onGroupingCreated,
}: PurchaseFilesTableProps) {
  const [purchases, setPurchases] = useState<PurchaseType[]>([]);
  const [loading, setLoading] = useState(false);
  const [page, setPage] = useState(0);
  const [totalPages, setTotalPages] = useState(0);
  const [selectedPurchase, setSelectedPurchase] = useState<PurchaseType | null>(
    null,
  );
  const [showModal, setShowModal] = useState(false);
  const [showGroupingModal, setShowGroupingModal] = useState(false);
  const [showManualPurchaseModal, setShowManualPurchaseModal] = useState(false);
  const [deleteTarget, setDeleteTarget] = useState<number | null>(null);
  const [selectedIds, setSelectedIds] = useState<Set<number>>(new Set());
  const [showBatchDateModal, setShowBatchDateModal] = useState(false);
  const [batchSaving, setBatchSaving] = useState(false);

  const debounceTimer = useRef<NodeJS.Timeout | null>(null);
  const {
    fetchPurchaseFiles,
    deletePurchaseFile,
    duplicatePurchase,
    updatePurchaseDate,
  } = usePurchase();

  const fetchPurchases = useCallback(async () => {
    if (!clientId) {
      setPurchases([]);
      return;
    }

    setLoading(true);
    try {
      const data = await fetchPurchaseFiles(clientId, page, 10);
      setPurchases(data.content || []);
      setSelectedIds(new Set());
      setTotalPages(data.totalPages || 0);
    } catch (error) {
      showError("Erro ao carregar arquivos de compra");
      logError("Erro em PurchaseFilesTable:", error);
    } finally {
      setLoading(false);
    }
  }, [clientId, page, fetchPurchaseFiles]);

  // biome-ignore lint/correctness/useExhaustiveDependencies: refreshKey is intentionally unused inside the effect — it only exists to force a refetch when the parent bumps it
  useEffect(() => {
    if (debounceTimer.current) clearTimeout(debounceTimer.current);

    debounceTimer.current = setTimeout(() => {
      fetchPurchases();
    }, 300);

    return () => {
      if (debounceTimer.current) clearTimeout(debounceTimer.current);
    };
  }, [fetchPurchases, refreshKey]);

  const handleDelete = (purchaseId: number) => {
    setDeleteTarget(purchaseId);
  };

  const confirmDeletePurchase = async () => {
    if (deleteTarget === null) return;
    const purchaseId = deleteTarget;
    setDeleteTarget(null);
    try {
      await deletePurchaseFile(purchaseId);
      showSuccess("Arquivo deletado com sucesso");
      fetchPurchases();
    } catch (error) {
      showError("Erro ao deletar arquivo");
      logError("Erro em PurchaseFilesTable:", error);
    }
  };

  const handleDuplicate = async (purchaseId: number) => {
    try {
      const result = await duplicatePurchase(purchaseId);
      showSuccess("Compra duplicada com a data de hoje");
      if (result.imageNotCopied) {
        showInfo(
          "A compra original tinha foto de comprovante vinculada. A cópia foi criada sem a foto.",
        );
      }
      fetchPurchases();
    } catch (error) {
      showError(
        error instanceof Error ? error.message : "Erro ao duplicar compra",
      );
    }
  };

  const handleViewProducts = (purchase: PurchaseType) => {
    setSelectedPurchase(purchase);
    setShowModal(true);
  };

  const formatDate = (dateString: string) => {
    const formatted = formatWallClockBR(dateString);
    return formatted === "—" ? dateString : formatted.slice(0, 17);
  };

  const formatDay = (key: string) => {
    const [y, m, d] = key.split("-");
    return y && m && d ? `${d}/${m}/${y}` : key;
  };

  // Agrupa pela data da última atualização, grupos do mais recente ao mais antigo
  const groups = useMemo(() => {
    const map = new Map<string, PurchaseType[]>();
    for (const purchase of purchases) {
      const key = dayKey(purchase.updatedAt);
      const list = map.get(key);
      if (list) list.push(purchase);
      else map.set(key, [purchase]);
    }
    return [...map.entries()]
      .sort(([a], [b]) => b.localeCompare(a))
      .map(([key, items]) => ({ key, items }));
  }, [purchases]);

  const toggleSelect = (purchaseId: number) => {
    setSelectedIds((prev) => {
      const next = new Set(prev);
      if (next.has(purchaseId)) next.delete(purchaseId);
      else next.add(purchaseId);
      return next;
    });
  };

  const allSelected =
    purchases.length > 0 && selectedIds.size === purchases.length;

  const toggleSelectAll = () => {
    setSelectedIds(
      allSelected ? new Set() : new Set(purchases.map((p) => p.id)),
    );
  };

  const handleBatchDate = async (date: string) => {
    if (!date) return;
    const ids = [...selectedIds];
    setBatchSaving(true);
    const results = await Promise.allSettled(
      ids.map((id) => updatePurchaseDate(id, date)),
    );
    setBatchSaving(false);
    setShowBatchDateModal(false);
    const failed = results.filter((r) => r.status === "rejected").length;
    if (failed === 0) {
      showSuccess(
        `Data alterada em ${ids.length} ${ids.length === 1 ? "compra" : "compras"}`,
      );
    } else {
      showError(
        `${failed} de ${ids.length} compras não puderam ser atualizadas`,
      );
    }
    fetchPurchases();
  };

  if (!clientId) {
    return (
      <div className="text-center py-12 text-gray-500">
        <p>Selecione um cliente para visualizar os arquivos de compra</p>
      </div>
    );
  }

  return (
    <div className="space-y-4">
      <div className="flex justify-between items-center gap-2 flex-wrap">
        <h2 className="text-lg font-semibold">Arquivos de Compra</h2>
        <div className="flex items-center gap-2">
          {selectedIds.size > 0 && (
            <button
              type="button"
              onClick={() => setShowBatchDateModal(true)}
              className="flex items-center gap-2 px-4 py-2 bg-white text-blue-700 border border-blue-600 rounded-lg hover:bg-blue-50 transition-colors"
            >
              <CalendarDays className="w-4 h-4" />
              Alterar data ({selectedIds.size})
            </button>
          )}
          <button
            type="button"
            onClick={() => setShowManualPurchaseModal(true)}
            disabled={!clientId}
            className={`flex items-center gap-2 px-4 py-2 bg-white text-green-700 border border-green-600 rounded-lg hover:bg-green-50 transition-colors ${
              !clientId ? "opacity-50 cursor-not-allowed" : ""
            }`}
          >
            <Plus className="w-4 h-4" />
            Criar Compra
          </button>
          <button
            type="button"
            onClick={() => setShowGroupingModal(true)}
            disabled={!clientId || purchases.length === 0}
            className={`flex items-center gap-2 px-4 py-2 bg-[var(--primary)] text-white rounded-lg hover:bg-[var(--primary-dark)] transition-colors ${
              !clientId || purchases.length === 0
                ? "opacity-50 cursor-not-allowed"
                : ""
            }`}
          >
            <Plus className="w-4 h-4" />
            Criar Agrupamento
          </button>
        </div>
      </div>

      {selectedIds.size > 0 && (
        <p className="text-sm text-gray-700">
          {selectedIds.size}{" "}
          {selectedIds.size === 1
            ? "compra selecionada"
            : "compras selecionadas"}
        </p>
      )}

      {loading ? (
        <div className="space-y-2">
          {[...Array(5)].map((_, i) => (
            <div
              // biome-ignore lint/suspicious/noArrayIndexKey: static-length skeleton placeholder list, no stable identity available
              key={i}
              className="h-16 bg-gray-200 animate-pulse rounded-lg"
            />
          ))}
        </div>
      ) : purchases.length === 0 ? (
        <div className="text-center py-12 text-gray-500">
          <p>Nenhum arquivo de compra encontrado</p>
        </div>
      ) : (
        <>
          <div className="hidden md:block overflow-x-auto">
            <table className="w-full border-collapse">
              <thead>
                <tr className="bg-gray-100 border-b border-gray-300">
                  <th className="p-3 w-10">
                    <input
                      type="checkbox"
                      checked={allSelected}
                      onChange={toggleSelectAll}
                      aria-label="Selecionar todas as compras"
                      className="w-4 h-4 accent-green-600 cursor-pointer"
                    />
                  </th>
                  <th className="text-left p-3 font-semibold">
                    Data da Compra
                  </th>
                  <th className="text-left p-3 font-semibold">Valor Total</th>
                  <th className="text-left p-3 font-semibold">
                    Última Atualização
                  </th>
                  <th className="text-center p-3 font-semibold">Ações</th>
                </tr>
              </thead>
              <tbody>
                {groups.map((group) => (
                  <Fragment key={group.key}>
                    <tr className="bg-green-50 border-y border-green-200">
                      <td
                        colSpan={5}
                        className="px-3 py-2 text-sm font-semibold text-green-800"
                      >
                        Atualizadas em {formatDay(group.key)} (
                        {group.items.length})
                      </td>
                    </tr>
                    {group.items.map((purchase) => (
                      <PurchaseFileTableRow
                        key={purchase.id}
                        purchase={purchase}
                        formatDate={formatDate}
                        onViewProducts={handleViewProducts}
                        onDelete={handleDelete}
                        onDuplicate={handleDuplicate}
                        selected={selectedIds.has(purchase.id)}
                        onToggleSelect={toggleSelect}
                      />
                    ))}
                  </Fragment>
                ))}
              </tbody>
            </table>
          </div>

          <div className="md:hidden space-y-3">
            <label className="flex items-center gap-2 text-sm text-gray-700">
              <input
                type="checkbox"
                checked={allSelected}
                onChange={toggleSelectAll}
                className="w-4 h-4 accent-green-600"
              />
              Selecionar todas
            </label>
            {groups.map((group) => (
              <div key={group.key} className="space-y-3">
                <p className="text-sm font-semibold text-green-800 border-b border-green-200 pb-1">
                  Atualizadas em {formatDay(group.key)} ({group.items.length})
                </p>
                {group.items.map((purchase) => (
                  <PurchaseFileCard
                    key={purchase.id}
                    purchase={purchase}
                    formatDate={formatDate}
                    onViewProducts={handleViewProducts}
                    onDelete={handleDelete}
                    onDuplicate={handleDuplicate}
                    selected={selectedIds.has(purchase.id)}
                    onToggleSelect={toggleSelect}
                  />
                ))}
              </div>
            ))}
          </div>

          {totalPages > 1 && (
            <div className="flex justify-center items-center gap-2 mt-4">
              <button
                type="button"
                onClick={() => setPage((p) => Math.max(0, p - 1))}
                disabled={page === 0}
                className="px-4 py-2 bg-gray-200 rounded-lg hover:bg-gray-300 disabled:opacity-50 disabled:cursor-not-allowed transition-colors"
              >
                Anterior
              </button>
              <span className="text-sm">
                Página {page + 1} de {totalPages}
              </span>
              <button
                type="button"
                onClick={() => setPage((p) => Math.min(totalPages - 1, p + 1))}
                disabled={page >= totalPages - 1}
                className="px-4 py-2 bg-gray-200 rounded-lg hover:bg-gray-300 disabled:opacity-50 disabled:cursor-not-allowed transition-colors"
              >
                Próxima
              </button>
            </div>
          )}
        </>
      )}

      {showGroupingModal && clientId && (
        <CriarAgrupamentoModal
          clientId={clientId}
          onClose={() => setShowGroupingModal(false)}
          onCreated={onGroupingCreated}
        />
      )}

      {showManualPurchaseModal && clientId && (
        <CreateManualPurchaseModal
          clientId={clientId}
          onClose={() => setShowManualPurchaseModal(false)}
          onCreated={fetchPurchases}
        />
      )}

      {showModal && selectedPurchase && clientId && (
        <InvoiceProductsModal
          purchaseId={selectedPurchase.id}
          purchaseDate={selectedPurchase.purchaseDate}
          clientId={clientId}
          combinedScoreId={selectedPurchase.combinedScoreId}
          combinedScoreStatus={selectedPurchase.combinedScoreStatus}
          onClose={() => {
            setShowModal(false);
            setSelectedPurchase(null);
          }}
          onUpdate={fetchPurchases}
          onClientChanged={() => {
            // A compra saiu da lista deste cliente — fecha o modal e recarrega.
            setShowModal(false);
            setSelectedPurchase(null);
            fetchPurchases();
          }}
        />
      )}

      <BatchChangeDateModal
        key={showBatchDateModal ? "open" : "closed"}
        open={showBatchDateModal}
        count={selectedIds.size}
        saving={batchSaving}
        onClose={() => setShowBatchDateModal(false)}
        onConfirm={handleBatchDate}
      />

      <ConfirmDeleteModal
        open={deleteTarget !== null}
        onClose={() => setDeleteTarget(null)}
        onConfirm={confirmDeletePurchase}
        title="Tem certeza que deseja deletar este arquivo de compra?"
      />
    </div>
  );
}
