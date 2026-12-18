import { fireEvent, render, screen } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";
import type {
  TransactionRequest,
  TransactionResponse,
} from "@/services/finance/transactionService";
import TransactionEditModal from "./TransactionEditModal";

function transaction(
  overrides: Partial<TransactionResponse> = {},
): TransactionResponse {
  return {
    id: 7,
    document: "DOC-77",
    history: "Pix recebido",
    category: "VENDAS_PIX",
    transactionType: "CREDITO",
    transactionDate: "2026-12-01",
    amount: 150.5,
    bank: "BANCO_DO_BRASIL",
    codHistory: "2606",
    batch: "00012",
    sourceAgency: "1234",
    ...overrides,
  };
}

function renderModal(tx: TransactionResponse) {
  const onSubmit = vi.fn<(data: TransactionRequest) => void>();
  render(
    <TransactionEditModal
      transaction={tx}
      categories={["VENDAS_PIX", "OUTROS"]}
      onClose={vi.fn()}
      onSubmit={onSubmit}
    />,
  );
  return onSubmit;
}

const save = () =>
  fireEvent.click(screen.getByRole("button", { name: /salvar/i }));
const input = (label: RegExp) =>
  screen.getByLabelText(label) as HTMLInputElement;

describe("TransactionEditModal — metadados bancários", () => {
  it("exibe os valores recebidos do backend", () => {
    renderModal(transaction());

    expect(input(/código de histórico/i).value).toBe("2606");
    expect(input(/lote/i).value).toBe("00012");
    expect(input(/agência de origem/i).value).toBe("1234");
    expect(input(/documento/i).value).toBe("DOC-77");
  });

  it('REGRESSÃO: valores ausentes NÃO são trocados por "001"', () => {
    renderModal(
      transaction({ codHistory: null, batch: null, sourceAgency: null }),
    );
    expect(input(/código de histórico/i).value).toBe("");
    expect(input(/lote/i).value).toBe("");
    expect(input(/agência de origem/i).value).toBe("");

    renderModal(transaction({ codHistory: "", batch: "", sourceAgency: "" }));
    expect(screen.queryByDisplayValue("001")).toBeNull();
  });

  it("REGRESSÃO: salvar sem mexer devolve os metadados originais, byte a byte", () => {
    const onSubmit = renderModal(transaction());

    save();

    expect(onSubmit).toHaveBeenCalledWith({
      document: "DOC-77",
      history: "Pix recebido",
      category: "VENDAS_PIX",
      transactionType: "CREDITO",
      transactionDate: "2026-12-01",
      amount: 150.5,
      codHistory: "2606",
      batch: "00012",
      sourceAgency: "1234",
    });
  });

  it('REGRESSÃO: lançamento do Sicoob (metadados vazios) é salvo com vazios, não com "001"', () => {
    const onSubmit = renderModal(
      transaction({ codHistory: "", batch: "", sourceAgency: "" }),
    );

    fireEvent.change(input(/^histórico/i), {
      target: { value: "Pix corrigido" },
    });
    save();

    const sent = onSubmit.mock.calls[0][0];
    expect(sent.history).toBe("Pix corrigido");
    expect(sent.codHistory).toBe("");
    expect(sent.batch).toBe("");
    expect(sent.sourceAgency).toBe("");
  });

  it("registro antigo com metadados NULOS continua nulo ao salvar (nada é inventado)", () => {
    const onSubmit = renderModal(
      transaction({
        codHistory: null,
        batch: null,
        sourceAgency: null,
        document: null,
      }),
    );

    save();

    const sent = onSubmit.mock.calls[0][0];
    expect(sent.codHistory).toBeNull();
    expect(sent.batch).toBeNull();
    expect(sent.sourceAgency).toBeNull();
  });

  it("valor alterado de propósito é enviado", () => {
    const onSubmit = renderModal(transaction());

    fireEvent.change(input(/lote/i), { target: { value: "99999" } });
    save();

    const sent = onSubmit.mock.calls[0][0];
    expect(sent.batch).toBe("99999");
    expect(sent.codHistory).toBe("2606");
    expect(sent.sourceAgency).toBe("1234");
  });

  it("limpar um metadado de propósito envia vazio (e não restaura o antigo)", () => {
    const onSubmit = renderModal(transaction());

    fireEvent.change(input(/lote/i), { target: { value: "" } });
    save();

    expect(onSubmit.mock.calls[0][0].batch).toBe("");
  });
});

describe("TransactionEditModal — documento e campos fora do contrato", () => {
  it("documento é opcional: editar sem documento envia texto vazio (limpa no backend)", () => {
    const onSubmit = renderModal(transaction({ document: null }));

    expect(input(/documento/i)).not.toBeRequired();
    save();

    expect(onSubmit.mock.calls[0][0].document).toBe("");
  });

  it("documento só com espaços é enviado como digitado (o backend faz trim e limpa)", () => {
    const onSubmit = renderModal(transaction());

    fireEvent.change(input(/documento/i), { target: { value: "   " } });
    save();

    expect(onSubmit.mock.calls[0][0].document).toBe("   ");
  });

  it("os campos de metadados não são obrigatórios (podem ser vazios no banco)", () => {
    renderModal(transaction({ codHistory: "", batch: "", sourceAgency: "" }));

    expect(input(/código de histórico/i)).not.toBeRequired();
    expect(input(/lote/i)).not.toBeRequired();
    expect(input(/agência de origem/i)).not.toBeRequired();
  });

  it("não envia `bank` (fora do contrato) e o campo Banco é somente leitura", () => {
    const onSubmit = renderModal(transaction());

    expect(input(/banco/i)).toHaveAttribute("readonly");
    save();

    expect(onSubmit.mock.calls[0][0]).not.toHaveProperty("bank");
    expect(Object.keys(onSubmit.mock.calls[0][0]).sort()).toEqual(
      [
        "amount",
        "batch",
        "category",
        "codHistory",
        "document",
        "history",
        "sourceAgency",
        "transactionDate",
        "transactionType",
      ].sort(),
    );
  });
});
