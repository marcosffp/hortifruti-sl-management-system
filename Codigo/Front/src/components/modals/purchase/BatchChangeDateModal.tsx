import { useState } from "react";
import ConfirmDeleteModal from "../common/ConfirmDeleteModal";

interface BatchChangeDateModalProps {
  open: boolean;
  count: number;
  saving: boolean;
  onClose: () => void;
  onConfirm: (date: string) => void;
}

export default function BatchChangeDateModal({
  open,
  count,
  saving,
  onClose,
  onConfirm,
}: BatchChangeDateModalProps) {
  const [date, setDate] = useState("");

  return (
    <ConfirmDeleteModal
      open={open}
      onClose={onClose}
      onConfirm={() => onConfirm(date)}
      title={`Alterar a data de ${count} ${count === 1 ? "compra" : "compras"}`}
      confirmDisabled={!date || saving}
    >
      <label className="block text-sm text-gray-600 mb-1" htmlFor="batch-date">
        Nova data da compra
      </label>
      <input
        id="batch-date"
        type="date"
        value={date}
        onChange={(e) => setDate(e.target.value)}
        className="w-full border border-gray-300 rounded-lg px-3 py-2"
      />
      <p className="text-xs text-gray-500 mt-2">
        A data será aplicada somente às compras selecionadas.
      </p>
    </ConfirmDeleteModal>
  );
}
