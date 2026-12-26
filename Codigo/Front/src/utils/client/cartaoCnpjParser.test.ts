import { describe, expect, it } from "vitest";
import fixture from "./__fixtures__/cartaoCnpjOcr.json";
import {
  CartaoCnpjNaoReconhecidoError,
  type OcrWord,
  parseCartaoCnpj,
} from "./cartaoCnpjParser";

const words = fixture as OcrWord[];

describe("parseCartaoCnpj", () => {
  it("extrai os campos do Cartão CNPJ de exemplo (saída real do OCR)", () => {
    const { dados, avisos } = parseCartaoCnpj(words);

    expect(dados).toEqual({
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
    });
    // Bairro tem 43 caracteres; o formulário corta em 30 (limite do boleto) e avisa.
    expect(avisos).toHaveLength(1);
    expect(avisos[0]).toMatch(/bairro .* será cortado/);
  });

  it("não confunde o porte (ME) com o nome fantasia", () => {
    expect(parseCartaoCnpj(words).dados.apelido).not.toMatch(/\bME$/);
  });

  it("não invade o rótulo seguinte (regressão do CI/Linux: apelido saía com 'DA' a mais)", () => {
    // O rótulo "CÓDIGO E DESCRIÇÃO DA ATIVIDADE" de baixo
    // lido com letras trocadas: o "DA" vazava para o apelido.
    const ocr = words.map((w) => {
      if (w.y0 > 910 && w.y0 < 930 && w.x0 < 400) {
        if (w.text === "CODIGO") return { ...w, text: "C0DIG0" };
        if (w.text === "E") return { ...w, text: "€" };
      }
      return w;
    });
    expect(parseCartaoCnpj(ocr).dados.apelido).toBe("B2S EMPREENDIMENTOS");
  });

  it("avisa quando o CNPJ lido tem dígito verificador inválido", () => {
    const adulterado = words.map((w) =>
      w.text === "43.286.275/0001-46"
        ? { ...w, text: "43.286.275/0001-47" }
        : w,
    );
    const { dados, avisos } = parseCartaoCnpj(adulterado);
    expect(dados.cpfCnpj).toBe("43286275000147");
    expect(avisos.some((a) => a.includes("CNPJ lido não é válido"))).toBe(true);
  });

  it("tolera ponto no lugar do hífen final do CNPJ (erro comum do OCR)", () => {
    const ocr = words.map((w) =>
      w.text === "43.286.275/0001-46"
        ? { ...w, text: "43.286.275/0001.46" }
        : w,
    );
    expect(parseCartaoCnpj(ocr).dados.cpfCnpj).toBe("43286275000146");
  });

  it("mantém vazio o que não foi identificado", () => {
    const semEmail = words.filter((w) => !w.text.includes("@"));
    expect(parseCartaoCnpj(semEmail).dados.email).toBe("");
  });

  it("rejeita um documento que não é Cartão CNPJ", () => {
    const outro: OcrWord[] = [
      { text: "Fatura", x0: 10, y0: 10, x1: 80, y1: 30, conf: 90 },
      { text: "mensal", x0: 90, y0: 10, x1: 160, y1: 30, conf: 90 },
    ];
    expect(() => parseCartaoCnpj(outro)).toThrow(CartaoCnpjNaoReconhecidoError);
  });
});
