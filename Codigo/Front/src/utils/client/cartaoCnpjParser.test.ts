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
      nome: "HORTA EXEMPLO & COMERCIO LTDA",
      apelido: "HORTA EXEMPLO",
      cpfCnpj: "11222333000181",
      email: "contato@exemplo.com",
      telefone: "(31) 3000-1234",
      cep: "30000000",
      endereco: "AV EXEMPLO",
      numero: "100",
      complemento: "",
      bairro: "BAIRRO FICTICIO EXEMPLO PARA TESTE TRUNCAMENTO",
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
    expect(parseCartaoCnpj(ocr).dados.apelido).toBe("HORTA EXEMPLO");
  });

  it("avisa quando o CNPJ lido tem dígito verificador inválido", () => {
    const adulterado = words.map((w) =>
      w.text === "11.222.333/0001-81"
        ? { ...w, text: "11.222.333/0001-82" }
        : w,
    );
    const { dados, avisos } = parseCartaoCnpj(adulterado);
    expect(dados.cpfCnpj).toBe("11222333000182");
    expect(avisos.some((a) => a.includes("CNPJ lido não é válido"))).toBe(true);
  });

  it("tolera ponto no lugar do hífen final do CNPJ (erro comum do OCR)", () => {
    const ocr = words.map((w) =>
      w.text === "11.222.333/0001-81"
        ? { ...w, text: "11.222.333/0001.81" }
        : w,
    );
    expect(parseCartaoCnpj(ocr).dados.cpfCnpj).toBe("11222333000181");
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
