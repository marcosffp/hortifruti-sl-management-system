"use client";

import { Camera, Download, X } from "lucide-react";
import { useCallback, useEffect, useState } from "react";
import { useCombinedScore } from "@/hooks/purchase/useCombinedScore";
import { usePurchase } from "@/hooks/purchase/usePurchase";
import type { PurchaseImageType } from "@/types/purchase/combinedScoreType";
import { formatWallClockDateBR } from "@/utils/common/dateUtils";
import { downloadBlob, MIME_TYPES } from "@/utils/common/fileDownload";
import { getFirstName, toFilenameSafe } from "@/utils/common/filenameUtils";
import { formatCurrency } from "@/utils/common/formatCurrency";
import { logError } from "@/utils/common/logger";
import { showError } from "@/utils/common/toastUtils";

interface CombinedScoreImagesModalProps {
  combinedScoreId: number;
  scoreNumber: string;
  clientName: string | null;
  onClose: () => void;
}

export default function CombinedScoreImagesModal({
  combinedScoreId,
  scoreNumber,
  clientName,
  onClose,
}: CombinedScoreImagesModalProps) {
  const [images, setImages] = useState<PurchaseImageType[]>([]);
  const [loading, setLoading] = useState(false);
  const [downloadingPdf, setDownloadingPdf] = useState(false);
  const [ampliada, setAmpliada] = useState<{
    purchaseId: number;
    url: string;
  } | null>(null);
  const { fetchImages: fetchImagesRequest, downloadPhotosPdf } =
    useCombinedScore();
  const { fetchPurchaseImage } = usePurchase();

  const fetchImages = useCallback(async () => {
    setLoading(true);
    try {
      setImages(await fetchImagesRequest(combinedScoreId));
    } catch (error) {
      showError("Erro ao carregar fotos do agrupamento");
      logError("Erro em CombinedScoreImagesModal:", error);
    } finally {
      setLoading(false);
    }
  }, [combinedScoreId, fetchImagesRequest]);

  useEffect(() => {
    fetchImages();
  }, [fetchImages]);

  const abrirFoto = async (purchaseId: number) => {
    try {
      const blob = await fetchPurchaseImage(purchaseId);
      setAmpliada({ purchaseId, url: URL.createObjectURL(blob) });
    } catch (error) {
      showError("Erro ao carregar a foto");
      logError("Erro em CombinedScoreImagesModal:", error);
    }
  };

  const fecharAmpliada = () => {
    if (ampliada) URL.revokeObjectURL(ampliada.url);
    setAmpliada(null);
  };

  const baixarPdf = async () => {
    setDownloadingPdf(true);
    try {
      const pdfBlob = await downloadPhotosPdf(combinedScoreId);
      const fileClientName = clientName
        ? toFilenameSafe(getFirstName(clientName))
        : `AGRUPAMENTO_${scoreNumber}`;
      downloadBlob(pdfBlob, `NOTINHAS_${fileClientName}.pdf`, {
        mimeType: MIME_TYPES.pdf,
      });
    } catch (error) {
      showError("Erro ao baixar PDF de fotos do agrupamento");
      logError("Erro em CombinedScoreImagesModal:", error);
    } finally {
      setDownloadingPdf(false);
    }
  };

  return (
    <div className="fixed inset-0 bg-black/50 flex items-center justify-center z-50 p-4">
      <div className="bg-white rounded-lg shadow-xl max-w-3xl w-full max-h-[90dvh] overflow-hidden flex flex-col">
        <div className="flex justify-between items-center p-6 border-gray-300 border-b">
          <h2 className="text-xl font-semibold">
            Fotos do Agrupamento {scoreNumber}
          </h2>
          <div className="flex items-center gap-2">
            {images.length > 0 && (
              <button
                type="button"
                onClick={baixarPdf}
                disabled={downloadingPdf}
                className="flex items-center gap-1.5 px-3 py-1.5 text-sm rounded bg-purple-600 text-white hover:bg-purple-700 disabled:opacity-50 disabled:cursor-not-allowed"
              >
                <Download className="w-4 h-4" />
                {downloadingPdf ? "Baixando..." : "Baixar PDF"}
              </button>
            )}
            <button
              aria-label="Fechar"
              type="button"
              onClick={onClose}
              className="p-2 hover:bg-gray-100 rounded-lg transition-colors"
            >
              <X className="w-5 h-5" />
            </button>
          </div>
        </div>

        <div className="flex-1 overflow-y-auto p-6">
          {loading ? (
            <div className="space-y-2">
              {[...Array(3)].map((_, i) => (
                <div
                  // biome-ignore lint/suspicious/noArrayIndexKey: skeleton placeholder, sem identidade estável
                  key={i}
                  className="h-16 bg-gray-200 animate-pulse rounded-lg"
                />
              ))}
            </div>
          ) : images.length === 0 ? (
            <div className="text-center py-12 text-gray-500">
              Nenhuma foto anexada a este agrupamento — só compras de clientes
              que exigem comprovante mantêm a foto da nota.
            </div>
          ) : (
            <div className="space-y-2">
              {images.map((image) => (
                <div
                  key={image.purchaseId}
                  className="flex items-center justify-between gap-3 border border-gray-200 rounded-lg p-3 hover:bg-gray-50"
                >
                  <div>
                    <p className="text-sm text-gray-700">
                      Compra #{image.purchaseId}
                    </p>
                    <p className="text-xs text-gray-500">
                      {formatWallClockDateBR(image.purchaseDate)} —{" "}
                      {formatCurrency(image.total)}
                    </p>
                  </div>
                  <button
                    type="button"
                    onClick={() => abrirFoto(image.purchaseId)}
                    className="flex items-center gap-1.5 px-3 py-1.5 text-sm rounded bg-purple-600 text-white hover:bg-purple-700"
                  >
                    <Camera className="w-4 h-4" />
                    Ver foto
                  </button>
                </div>
              ))}
            </div>
          )}
        </div>
      </div>

      {ampliada && (
        <button
          type="button"
          data-dialog-escape="own"
          className="fixed inset-0 bg-black/80 flex items-center justify-center z-[60] p-4"
          onClick={fecharAmpliada}
          onKeyDown={(e) => e.key === "Escape" && fecharAmpliada()}
        >
          {/* biome-ignore lint: foto original baixada do R2 como blob, não é asset do next/image */}
          <img
            src={ampliada.url}
            alt={`Comprovante da compra ${ampliada.purchaseId}`}
            className="max-w-full max-h-full rounded-lg"
          />
        </button>
      )}
    </div>
  );
}
