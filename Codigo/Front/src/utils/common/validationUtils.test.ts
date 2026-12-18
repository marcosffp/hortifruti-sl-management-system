import { describe, expect, it } from "vitest";
import {
  formatarCEP,
  formatarCNPJ,
  formatarCPF,
  formatarIEMinasGerais,
  formatarTelefone,
  validarArquivos,
  validarCEP,
  validarCNPJ,
  validarCPF,
  validarCPFouCNPJ,
  validarEmail,
  validarIEMinasGerais,
  validarTelefone,
} from "./validationUtils";

describe("validarCPF", () => {
  it("aceita CPF válido com e sem máscara", () => {
    expect(validarCPF("52998224725")).toBe(true);
    expect(validarCPF("529.982.247-25")).toBe(true);
    expect(validarCPF("  529.982.247-25  ")).toBe(true);
  });

  it("rejeita dígito verificador errado", () => {
    expect(validarCPF("52998224726")).toBe(false); // 2º dígito
    expect(validarCPF("52998224715")).toBe(false); // 1º dígito
  });

  it("rejeita sequências de dígitos repetidos", () => {
    expect(validarCPF("11111111111")).toBe(false);
    expect(validarCPF("000.000.000-00")).toBe(false);
  });

  it("rejeita tamanho incorreto, vazio e texto", () => {
    expect(validarCPF("")).toBe(false);
    expect(validarCPF("1234567890")).toBe(false);
    expect(validarCPF("529982247255")).toBe(false);
    expect(validarCPF("abc")).toBe(false);
  });
});

describe("validarCNPJ", () => {
  it("aceita CNPJ numérico válido com e sem máscara", () => {
    expect(validarCNPJ("11222333000181")).toBe(true);
    expect(validarCNPJ("11.222.333/0001-81")).toBe(true);
  });

  it("aceita CNPJ alfanumérico válido (exemplo oficial da Receita)", () => {
    expect(validarCNPJ("12ABC34501DE35")).toBe(true);
    expect(validarCNPJ("12.ABC.345/01DE-35")).toBe(true);
    expect(validarCNPJ("12.abc.345/01de-35")).toBe(true);
  });

  it("rejeita dígito verificador errado", () => {
    expect(validarCNPJ("11222333000182")).toBe(false);
    expect(validarCNPJ("12ABC34501DE36")).toBe(false);
  });

  it("rejeita dígitos verificadores não numéricos", () => {
    expect(validarCNPJ("12ABC34501DEAB")).toBe(false);
  });

  it("rejeita caracteres repetidos, tamanho incorreto e vazio", () => {
    expect(validarCNPJ("00000000000000")).toBe(false);
    expect(validarCNPJ("1122233300018")).toBe(false);
    expect(validarCNPJ("")).toBe(false);
  });
});

describe("validarCPFouCNPJ", () => {
  it("decide pelo tamanho do valor sem máscara", () => {
    expect(validarCPFouCNPJ("529.982.247-25")).toBe(true);
    expect(validarCPFouCNPJ("11.222.333/0001-81")).toBe(true);
    expect(validarCPFouCNPJ("12.ABC.345/01DE-35")).toBe(true);
  });

  it("rejeita documento inválido, tamanho diferente de 11/14 e vazio", () => {
    expect(validarCPFouCNPJ("529.982.247-26")).toBe(false);
    expect(validarCPFouCNPJ("11.222.333/0001-82")).toBe(false);
    expect(validarCPFouCNPJ("12345")).toBe(false);
    expect(validarCPFouCNPJ("")).toBe(false);
  });
});

describe("validarIEMinasGerais", () => {
  // Dígito verificador calculado à mão com a regra implementada (pesos 1,2 alternados nos 12
  // primeiros dígitos; produto >= 10 soma os algarismos; dígito = 10 - soma % 10).
  // 123456789012 -> 1, 4, 3, 8, 5, 3 (12), 7, 7 (16), 9, 0, 1, 4 = soma 52 -> 10 - 2 = 8
  it("aceita 13 dígitos com dígito verificador correto, com ou sem máscara", () => {
    expect(validarIEMinasGerais("1234567890128")).toBe(true);
    expect(validarIEMinasGerais("123.456.789.0128")).toBe(true);
  });

  it("rejeita dígito verificador incorreto", () => {
    expect(validarIEMinasGerais("1234567890126")).toBe(false);
  });

  it("rejeita tamanho incorreto e vazio", () => {
    expect(validarIEMinasGerais("123456789012")).toBe(false);
    expect(validarIEMinasGerais("12345678901287")).toBe(false);
    expect(validarIEMinasGerais("")).toBe(false);
  });
});

describe("formatarIEMinasGerais", () => {
  it("aplica a máscara progressivamente", () => {
    expect(formatarIEMinasGerais("12")).toBe("12");
    expect(formatarIEMinasGerais("1234")).toBe("123.4");
    expect(formatarIEMinasGerais("1234567")).toBe("123.456.7");
    expect(formatarIEMinasGerais("1234567890128")).toBe("123.456.789.0128");
  });

  it("ignora não dígitos e limita a 13 dígitos", () => {
    expect(formatarIEMinasGerais("abc123.456")).toBe("123.456");
    expect(formatarIEMinasGerais("12345678901289999")).toBe("123.456.789.0128");
  });
});

describe("formatadores de documento", () => {
  it("formatarCPF", () => {
    expect(formatarCPF("52998224725")).toBe("529.982.247-25");
    expect(formatarCPF("529.982.247-25")).toBe("529.982.247-25");
    expect(formatarCPF("")).toBe("");
  });

  it("formatarCNPJ numérico e alfanumérico", () => {
    expect(formatarCNPJ("11222333000181")).toBe("11.222.333/0001-81");
    expect(formatarCNPJ("12abc34501de35")).toBe("12.ABC.345/01DE-35");
    expect(formatarCNPJ("")).toBe("");
  });

  it("formatarCNPJ devolve o texto limpo quando incompleto", () => {
    expect(formatarCNPJ("1122")).toBe("1122");
  });
});

describe("telefone", () => {
  it("valida fixo (10) e celular (11 com nono dígito 9)", () => {
    expect(validarTelefone("(31) 3333-4444")).toBe(true);
    expect(validarTelefone("(31) 99999-4444")).toBe(true);
  });

  it("rejeita celular sem 9, tamanhos fora de 10-11 e vazio", () => {
    expect(validarTelefone("(31) 89999-4444")).toBe(false);
    expect(validarTelefone("333344")).toBe(false);
    expect(validarTelefone("319999944445")).toBe(false);
    expect(validarTelefone("")).toBe(false);
  });

  it("formatarTelefone", () => {
    expect(formatarTelefone("31999994444")).toBe("(31) 99999-4444");
    expect(formatarTelefone("3133334444")).toBe("(31) 3333-4444");
    expect(formatarTelefone("12345")).toBe("12345");
    expect(formatarTelefone("")).toBe("");
  });
});

describe("CEP", () => {
  it("valida 8 dígitos, com ou sem hífen", () => {
    expect(validarCEP("30130-010")).toBe(true);
    expect(validarCEP("30130010")).toBe(true);
    expect(validarCEP("3013001")).toBe(false);
    expect(validarCEP("")).toBe(false);
  });

  it("formatarCEP", () => {
    expect(formatarCEP("30130010")).toBe("30130-010");
    expect(formatarCEP("")).toBe("");
  });
});

describe("validarEmail", () => {
  it("aceita formato usuario@dominio.tld", () => {
    expect(validarEmail("a@b.co")).toBe(true);
    expect(validarEmail("nome.sobrenome@empresa.com.br")).toBe(true);
  });

  it("rejeita formatos inválidos e vazio", () => {
    expect(validarEmail("sem-arroba.com")).toBe(false);
    expect(validarEmail("a@b")).toBe(false);
    expect(validarEmail("a b@c.com")).toBe(false);
    expect(validarEmail("")).toBe(false);
  });
});

describe("validarArquivos", () => {
  function arquivo(name: string, type: string, size: number): File {
    const file = new File(["x"], name, { type });
    Object.defineProperty(file, "size", { value: size });
    return file;
  }

  it("devolve a lista quando todos são PDFs de até 10MB", () => {
    const pdf = arquivo("a.pdf", "application/pdf", 1024);
    const limite = arquivo("b.pdf", "application/pdf", 10 * 1024 * 1024);
    expect(validarArquivos([pdf, limite])).toEqual([pdf, limite]);
  });

  it("devolve mensagem para arquivo acima de 10MB", () => {
    const grande = arquivo("g.pdf", "application/pdf", 10 * 1024 * 1024 + 1);
    expect(validarArquivos([grande])).toBe(
      "O arquivo g.pdf excede o limite de 10MB.",
    );
  });

  it("devolve mensagem para arquivo que não é PDF", () => {
    const img = arquivo("f.png", "image/png", 10);
    expect(validarArquivos([img])).toBe("O arquivo f.png não é um PDF.");
  });

  it("acumula as mensagens quando há mais de um problema", () => {
    const img = arquivo("f.png", "image/png", 10);
    const grande = arquivo("g.pdf", "application/pdf", 11 * 1024 * 1024);
    const resultado = validarArquivos([img, grande]);
    expect(resultado).toContain("f.png não é um PDF");
    expect(resultado).toContain("g.pdf excede o limite");
  });

  it("lista vazia é válida", () => {
    expect(validarArquivos([])).toEqual([]);
  });
});
