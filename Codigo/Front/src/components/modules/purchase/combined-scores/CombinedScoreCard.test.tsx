import { render, screen } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";
import CombinedScoreCard from "./CombinedScoreCard";
import type { ScoreWithBilletInfo } from "./types";

// Resposta real de GET /combined-scores (CombinedScoreResponse): o número vem em `yourNumber`.
const score: ScoreWithBilletInfo = {
  id: 42,
  clientId: 3,
  totalValue: 100,
  dueDate: null,
  confirmedAt: "2026-12-01",
  status: "PENDENTE",
  hasBillet: false,
  hasInvoice: false,
  yourNumber: "AG-2026-42",
  invoiceRef: null,
};

function renderCard(overrides: Partial<ScoreWithBilletInfo> = {}) {
  const noop = vi.fn();
  return render(
    <CombinedScoreCard
      score={{ ...score, ...overrides }}
      client={null}
      isProcessing={false}
      isActionProcessing={false}
      onViewProducts={noop}
      onViewImages={noop}
      onSendDocuments={noop}
      onCombinedClick={noop}
      onShowBillet={noop}
      onOpenClientNumberModal={noop}
      onShowInvoice={noop}
      onInvoiceClick={noop}
      onTogglePayment={noop}
      onDeleteClick={noop}
      onEditClick={noop}
    />,
  );
}

describe("CombinedScoreCard — número do agrupamento", () => {
  it("mostra o `yourNumber` enviado pelo backend (antes lia `number` e mostrava o id)", () => {
    renderCard();
    expect(screen.getByRole("heading", { level: 3 })).toHaveTextContent(
      "Agrupamento AG-2026-42",
    );
  });

  it("sem número informado (null) cai no id", () => {
    renderCard({ yourNumber: null });
    expect(screen.getByRole("heading", { level: 3 })).toHaveTextContent(
      "Agrupamento 42",
    );
  });
});
