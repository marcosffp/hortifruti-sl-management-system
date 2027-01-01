import ShowBilletDataModal from "@/components/modals/billet/ShowBilletDataModal";
import ShowBilletModal from "@/components/modals/billet/ShowBilletModal";
import WildcardBilletModal from "@/components/modals/billet/WildcardBilletModal";
import ConfirmDeleteModal from "@/components/modals/common/ConfirmDeleteModal";
import ShowInvoiceAndBilletModal from "@/components/modals/invoice/ShowInvoiceAndBilletModal";
import ShowInvoiceDataModal from "@/components/modals/invoice/ShowInvoiceDataModal";
import ShowInvoiceModal from "@/components/modals/invoice/ShowInvoiceModal";
import AdditionalDataModal from "@/components/modals/purchase/AdditionalDataModal";
import ClientNumberModal from "@/components/modals/purchase/ClientNumberModal";
import CombinedScoreImagesModal from "@/components/modals/purchase/CombinedScoreImagesModal";
import EditGroupingModal from "@/components/modals/purchase/EditGroupingModal";
import GroupedProductsModal from "@/components/modals/purchase/GroupedProductsModal";
import SendGroupingDocumentsModal from "@/components/modals/purchase/SendGroupingDocumentsModal";
import GameLoadingOverlay from "@/components/ui/GameLoadingOverlay";
import type { InvoiceWithBilletResult } from "@/types/invoice/invoiceType";
import type { ClientResponse } from "@/types/purchase/clientType";
import type { ScoreModalState, ScoreWithBilletInfo } from "./types";

export interface BilletResultModalState {
  score: ScoreWithBilletInfo;
  pdf: Blob;
  clientNumber: string | null;
  useStandardFileName?: boolean;
}

export interface InvoiceResultModalState {
  score: ScoreWithBilletInfo;
  pdf: Blob;
}

export interface InvoiceBilletResultModalState {
  score: ScoreWithBilletInfo;
  result: InvoiceWithBilletResult;
}

interface CombinedScoreModalsProps {
  modal: ScoreModalState;
  clientName: string | null;
  client: ClientResponse | null;
  onCloseModal: () => void;
  isActionProcessing: (id: number) => boolean;
  onConfirmDelete: (id: number) => void;
  onConfirmWildcardBillet: (
    number: string,
    value: number,
    dueDate?: string,
  ) => void;
  onConfirmClientNumber: (
    groupId: number,
    number: string,
    dueDate?: string,
    useStandardFileName?: boolean,
  ) => void;
  onConfirmAdditionalData: (
    scoreId: number,
    combinedFlow: boolean,
    dadosAdicionais: string,
  ) => void;
  onRefetch: () => void;

  // Modais de resultado assíncrono — ver comentário em CombinedScoresCards.tsx sobre por que
  // ficam fora do discriminated union acima.
  billetResultModal: BilletResultModalState | null;
  onCloseBilletResult: () => void;
  invoiceResultModal: InvoiceResultModalState | null;
  onCloseInvoiceResult: () => void;
  invoiceBilletResultModal: InvoiceBilletResultModalState | null;
  onCloseInvoiceBilletResult: () => void;

  isGenerating: boolean;
}

export default function CombinedScoreModals({
  modal,
  clientName,
  client,
  onCloseModal,
  isActionProcessing,
  onConfirmDelete,
  onConfirmWildcardBillet,
  onConfirmClientNumber,
  onConfirmAdditionalData,
  onRefetch,
  billetResultModal,
  onCloseBilletResult,
  invoiceResultModal,
  onCloseInvoiceResult,
  invoiceBilletResultModal,
  onCloseInvoiceBilletResult,
  isGenerating,
}: CombinedScoreModalsProps) {
  return (
    <>
      {modal.type === "products" && (
        <GroupedProductsModal
          combinedScoreId={modal.score.id}
          scoreNumber={modal.score.yourNumber || String(modal.score.id)}
          onClose={onCloseModal}
        />
      )}

      {modal.type === "images" && (
        <CombinedScoreImagesModal
          combinedScoreId={modal.score.id}
          scoreNumber={modal.score.yourNumber || String(modal.score.id)}
          clientName={clientName}
          onClose={onCloseModal}
        />
      )}

      {modal.type === "sendDocuments" && (
        <SendGroupingDocumentsModal
          open={true}
          onClose={onCloseModal}
          score={modal.score}
          client={client}
        />
      )}

      {modal.type === "editGrouping" && (
        <EditGroupingModal
          score={modal.score}
          currentClientName={clientName}
          onClose={onCloseModal}
          onChanged={onRefetch}
        />
      )}

      <ConfirmDeleteModal
        open={modal.type === "deleteConfirm"}
        onClose={onCloseModal}
        confirmDisabled={
          modal.type === "deleteConfirm"
            ? isActionProcessing(modal.score.id)
            : false
        }
        onConfirm={() => {
          if (modal.type === "deleteConfirm") {
            onConfirmDelete(modal.score.id);
          }
          onCloseModal();
        }}
        title={`Tem certeza que deseja deletar o agrupamento ${
          modal.type === "deleteConfirm"
            ? modal.score.yourNumber || modal.score.id
            : ""
        }? Esta ação não pode ser desfeita.`}
      />

      <WildcardBilletModal
        open={modal.type === "wildcardBillet"}
        onClose={onCloseModal}
        onConfirm={(number, value, dueDate) => {
          onCloseModal();
          onConfirmWildcardBillet(number, value, dueDate);
        }}
      />

      {billetResultModal && (
        <ShowBilletModal
          isOpen={true}
          onClose={onCloseBilletResult}
          billetData={billetResultModal.pdf}
          scoreNumber={
            billetResultModal.score.yourNumber || billetResultModal.score.id
          }
          clientNumber={billetResultModal.clientNumber}
          clientName={clientName}
          useStandardFileName={billetResultModal.useStandardFileName}
        />
      )}

      {modal.type === "billetData" && modal.score.billetInfo && (
        <ShowBilletDataModal
          isOpen={true}
          onClose={onCloseModal}
          billetData={modal.score.billetInfo}
          combinedScoreId={modal.score.id}
          clientNumber={
            modal.score.yourNumber || modal.score.billetInfo?.seuNumero || null
          }
          onBilletCancelled={onRefetch}
        />
      )}

      <ClientNumberModal
        open={modal.type === "clientNumber"}
        onClose={onCloseModal}
        clientName={clientName}
        totalValue={
          modal.type === "clientNumber" ? modal.totalValue : undefined
        }
        onConfirm={(number, dueDate, useStandardFileName) => {
          if (modal.type === "clientNumber") {
            const { groupId } = modal;
            onCloseModal();
            onConfirmClientNumber(
              groupId,
              number,
              dueDate,
              useStandardFileName,
            );
          }
        }}
      />

      {invoiceResultModal && (
        <ShowInvoiceModal
          isOpen={true}
          onClose={onCloseInvoiceResult}
          invoiceData={invoiceResultModal.pdf}
          scoreNumber={
            invoiceResultModal.score.yourNumber || invoiceResultModal.score.id
          }
          ref={invoiceResultModal.score.invoiceRef || ""}
          invoiceNumber={invoiceResultModal.score.invoiceInfo?.number}
        />
      )}

      {modal.type === "invoiceData" && modal.score.invoiceInfo && (
        <ShowInvoiceDataModal
          isOpen={true}
          onClose={onCloseModal}
          invoiceData={modal.score.invoiceInfo}
          onInvoiceCancelled={onRefetch}
        />
      )}

      {modal.type === "additionalData" && (
        <AdditionalDataModal
          isOpen={true}
          onClose={onCloseModal}
          onConfirm={(dadosAdicionais) => {
            const { score, combinedFlow } = modal;
            onCloseModal();
            onConfirmAdditionalData(score.id, combinedFlow, dadosAdicionais);
          }}
          scoreNumber={modal.score.yourNumber || modal.score.id}
        />
      )}

      <GameLoadingOverlay
        isOpen={isGenerating}
        title="Gerando documento"
        messages={[
          "Conectando aos servidores fiscais...",
          "Processando nota fiscal e/ou boleto...",
          "Isso pode levar alguns instantes...",
          "Quase lá...",
        ]}
      />

      {invoiceBilletResultModal && (
        <ShowInvoiceAndBilletModal
          isOpen={true}
          onClose={onCloseInvoiceBilletResult}
          danfeBlob={invoiceBilletResultModal.result.danfeBlob}
          xmlBlob={invoiceBilletResultModal.result.xmlBlob}
          billetBlob={invoiceBilletResultModal.result.billetBlob}
          scoreNumber={
            invoiceBilletResultModal.score.yourNumber ||
            invoiceBilletResultModal.score.id
          }
          invoiceNumber={invoiceBilletResultModal.result.invoiceNumber}
          billetNumber={invoiceBilletResultModal.result.billetNumber}
        />
      )}
    </>
  );
}
