import { fireEvent, render, screen, waitFor } from "@testing-library/react";
import { beforeEach, describe, expect, it, vi } from "vitest";
import {
  CartaoCnpjArquivoInvalidoError,
  cartaoCnpjService,
} from "@/services/client/cartaoCnpjService";
import { CartaoCnpjNaoReconhecidoError } from "@/utils/client/cartaoCnpjParser";
import ClientForm from "./ClientForm";

vi.mock("@/services/client/cartaoCnpjService", async (importOriginal) => ({
  ...(await importOriginal<
    typeof import("@/services/client/cartaoCnpjService")
  >()),
  cartaoCnpjService: { extrair: vi.fn() },
}));

const extrair = vi.mocked(cartaoCnpjService.extrair);

const dados = {
  nome: "B2S SOLUCOES & EMPREENDIMENTOS LTDA",
  apelido: "B2S EMPREENDIMENTOS",
  cpfCnpj: "43286275000146",
  email: "b2sadm2@gmail.com",
  telefone: "(31) 9261-0615",
  cep: "33040260",
  endereco: "AV BEIRA-RIO",
  numero: "6830",
  complemento: "",
  bairro: "DISTRITO INDUSTRIAL DEPUTADO SIMAO DA CUNHA",
  cidade: "SANTA LUZIA",
  estado: "MG",
};

function renderForm(enableCnpjImport = true) {
  const onSubmit = vi.fn().mockResolvedValue(undefined);
  render(
    <ClientForm
      onSubmit={onSubmit}
      isSubmitting={false}
      title="Novo Cliente"
      subtitle="Preencha"
      submitButtonText="Salvar Cliente"
      enableCnpjImport={enableCnpjImport}
    />,
  );
  return { onSubmit };
}

const pdf = () => new File(["%PDF"], "cartao.pdf", { type: "application/pdf" });
const upload = (file: File) =>
  fireEvent.change(screen.getByLabelText("Arquivo do Cartão CNPJ"), {
    target: { files: [file] },
  });
const value = (label: RegExp) =>
  (screen.getByLabelText(label) as HTMLInputElement).value;

describe("ClientForm - importação de Cartão CNPJ", () => {
  beforeEach(() => vi.clearAllMocks());

  it("não mostra a importação quando não habilitada", () => {
    renderForm(false);
    expect(screen.queryByText("Importar Cartão CNPJ")).toBeNull();
  });

  it("preenche o formulário sem salvar o cliente", async () => {
    extrair.mockResolvedValue({ dados, avisos: [] });
    const { onSubmit } = renderForm();

    upload(pdf());

    await waitFor(() =>
      expect(value(/Nome Completo/)).toBe(
        "B2S SOLUCOES & EMPREENDIMENTOS LTDA",
      ),
    );
    expect(value(/Apelido/)).toBe("B2S EMPREENDIMENTOS");
    expect(value(/CPF\/CNPJ/)).toBe("43.286.275/0001-46");
    expect(value(/E-mail/)).toBe("b2sadm2@gmail.com");
    expect(value(/Telefone/)).toBe("(31) 9261-0615");
    expect(value(/^CEP/)).toBe("33040-260");
    expect(value(/Endereço \*/)).toBe("AV BEIRA-RIO");
    expect(value(/Número \*/)).toBe("6830");
    expect(value(/Bairro/)).toBe("DISTRITO INDUSTRIAL DEPUTADO S");
    expect(value(/Cidade/)).toBe("SANTA LUZIA");
    expect(value(/Estado/)).toBe("MG");
    expect(onSubmit).not.toHaveBeenCalled();
    expect(screen.queryByText("CPF/CNPJ inválido")).toBeNull();
  });

  it("sinaliza CNPJ inválido e mostra os avisos do documento", async () => {
    extrair.mockResolvedValue({
      dados: { ...dados, cpfCnpj: "43286275000147" },
      avisos: ["O CNPJ lido não é válido (dígito verificador)."],
    });
    renderForm();

    upload(pdf());

    expect(await screen.findByText("CPF/CNPJ inválido")).toBeTruthy();
    expect(screen.getByText(/CNPJ lido não é válido/)).toBeTruthy();
  });

  it("não apaga o que o usuário já digitou quando o campo não foi identificado", async () => {
    extrair.mockResolvedValue({
      dados: { ...dados, complemento: "" },
      avisos: [],
    });
    renderForm();
    fireEvent.change(screen.getByLabelText(/Complemento/), {
      target: { value: "Sala 2" },
    });

    upload(pdf());

    await waitFor(() => expect(value(/Cidade/)).toBe("SANTA LUZIA"));
    expect(value(/Complemento/)).toBe("Sala 2");
  });

  it.each([
    new CartaoCnpjArquivoInvalidoError("Formato não suportado."),
    new CartaoCnpjNaoReconhecidoError(),
  ])("mostra a mensagem quando o documento não pode ser processado", async (erro) => {
    extrair.mockRejectedValue(erro);
    renderForm();

    upload(pdf());

    expect((await screen.findByRole("alert")).textContent).toBe(erro.message);
    expect(value(/Nome Completo/)).toBe("");
  });

  it("mostra mensagem genérica em falha inesperada de leitura", async () => {
    extrair.mockRejectedValue(new Error("worker caiu"));
    renderForm();

    upload(pdf());

    expect((await screen.findByRole("alert")).textContent).toMatch(
      /Não foi possível ler o documento/,
    );
  });
});
