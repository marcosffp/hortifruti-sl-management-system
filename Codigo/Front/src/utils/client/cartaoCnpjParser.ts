/**
 * Interpreta o resultado do OCR de um Cartão CNPJ ("Comprovante de Inscrição e de Situação
 * Cadastral" da Receita Federal) e devolve os campos do cadastro de cliente.
 *
 * O layout do documento é sempre o mesmo, então a leitura é posicional: acha os rótulos
 * ("LOGRADOURO", "BAIRRO/DISTRITO"...) e pega o que está escrito logo abaixo de cada um, dentro da
 * caixa daquele campo. Não depende de IA nem de ordem de leitura do OCR.
 */
import { BAIRRO_MAX_LENGTH } from "@/components/forms/client-form/constants";
import { validarCPFouCNPJ } from "@/utils/common/validationUtils";

export interface OcrWord {
  text: string;
  x0: number;
  y0: number;
  x1: number;
  y1: number;
  /** Confiança do OCR, 0-100. */
  conf: number;
}

export interface CartaoCnpjDados {
  nome: string;
  apelido: string;
  cpfCnpj: string;
  email: string;
  telefone: string;
  cep: string;
  endereco: string;
  numero: string;
  complemento: string;
  bairro: string;
  cidade: string;
  estado: string;
}

export interface CartaoCnpjResultado {
  dados: CartaoCnpjDados;
  /** Pontos que o usuário precisa conferir (CNPJ inválido, situação baixada, campo ausente...). */
  avisos: string[];
}

export class CartaoCnpjNaoReconhecidoError extends Error {
  constructor() {
    super(
      "Não foi possível reconhecer um Cartão CNPJ nesse arquivo. Use o PDF do " +
        "Comprovante de Inscrição e de Situação Cadastral, emitido pela Receita Federal.",
    );
  }
}

const UFS = new Set(
  "AC AL AP AM BA CE DF ES GO MA MT MS MG PA PB PR PE PI RJ RN RS RO RR SC SP SE TO".split(
    " ",
  ),
);

/** Palavras com confiança menor que isso são ruído do OCR (ex.: "********" lido como "lalala"). */
const MIN_CONF = 40;

type LabelKey =
  | "empresarial"
  | "fantasia"
  | "porte"
  | "logradouro"
  | "numero"
  | "complemento"
  | "cep"
  | "bairro"
  | "municipio"
  | "uf"
  | "email"
  | "telefone"
  | "situacao"
  // Rótulos que só servem para delimitar a área do campo de cima.
  | "limite";

const LABELS: Array<{ key: LabelKey; tokens: string[] }> = [
  { key: "empresarial", tokens: ["NOME", "EMPRESARIAL"] },
  { key: "fantasia", tokens: ["TITULO", "DO", "ESTABELECIMENTO"] },
  { key: "porte", tokens: ["PORTE"] },
  { key: "logradouro", tokens: ["LOGRADOURO"] },
  { key: "numero", tokens: ["NUMERO"] },
  { key: "complemento", tokens: ["COMPLEMENTO"] },
  { key: "cep", tokens: ["CEP"] },
  { key: "bairro", tokens: ["BAIRRO/DISTRITO"] },
  { key: "municipio", tokens: ["MUNICIPIO"] },
  { key: "uf", tokens: ["UF"] },
  { key: "email", tokens: ["ENDERECO", "ELETRONICO"] },
  { key: "telefone", tokens: ["TELEFONE"] },
  { key: "situacao", tokens: ["SITUACAO", "CADASTRAL"] },
  // Basta uma palavra: o OCR erra letras soltas ("E", "DA") e, sem o limite, o campo de cima
  // engole o texto do rótulo seguinte.
  { key: "limite", tokens: ["CODIGO"] },
  { key: "limite", tokens: ["FEDERATIVO"] },
  { key: "limite", tokens: ["MOTIVO"] },
  { key: "limite", tokens: ["DATA"] },
];

interface Label {
  key: LabelKey;
  x0: number;
  y0: number;
  /** Altura de uma linha de texto do rótulo, para dimensionar a área do campo. */
  h: number;
  /** Limite direito da caixa do campo (início do próximo rótulo na mesma linha). */
  right: number;
}

const normalize = (text: string) =>
  text
    .normalize("NFD")
    .replace(/[\u0300-\u036f]/g, "")
    .toUpperCase()
    .replace(/[^A-Z0-9/]/g, "");

function distance(a: string, b: string, max: number): number {
  if (Math.abs(a.length - b.length) > max) return max + 1;
  let prev = Array.from({ length: b.length + 1 }, (_, i) => i);
  for (let i = 1; i <= a.length; i++) {
    const row = [i];
    for (let j = 1; j <= b.length; j++) {
      row[j] = Math.min(
        prev[j] + 1,
        row[j - 1] + 1,
        prev[j - 1] + (a[i - 1] === b[j - 1] ? 0 : 1),
      );
    }
    prev = row;
  }
  return prev[b.length];
}

/** O OCR troca letras parecidas ("INSCRIGAO"); rótulos longos toleram erros, curtos não. */
function sameToken(word: string, token: string): boolean {
  const w = normalize(word);
  if (w === token) return true;
  if (token.length < 6) return false;
  return (
    distance(w, token, token.length >= 9 ? 2 : 1) <= (token.length >= 9 ? 2 : 1)
  );
}

/**
 * Altura típica de uma linha de texto. A altura do rótulo em si não serve: acento ("TÍTULO") ou
 * cedilha aumentam a caixa de uma palavra e, com isso, a área do campo passava a engolir o
 * rótulo da linha de baixo.
 */
function medianLineHeight(words: OcrWord[]): number {
  const heights = words
    .filter((w) => w.conf >= 60 && /^[A-Za-z0-9]+$/.test(w.text))
    .map((w) => w.y1 - w.y0)
    .sort((a, b) => a - b);
  return Math.max(heights[Math.floor(heights.length / 2)] ?? 0, 14);
}

function findLabels(words: OcrWord[], lineHeight: number): Label[] {
  // Ordem de leitura aproximada: por linha (y) e depois x.
  const ordered = [...words].sort((a, b) => a.y0 - b.y0 || a.x0 - b.x0);
  const found: Label[] = [];

  for (const { key, tokens } of LABELS) {
    for (const start of ordered) {
      if (!sameToken(start.text, tokens[0])) continue;
      // Os demais tokens vêm na mesma linha, logo à direita.
      let last = start;
      let ok = true;
      for (const token of tokens.slice(1)) {
        const next = ordered
          .filter(
            (w) =>
              w !== last &&
              Math.abs(w.y0 - start.y0) < 12 &&
              w.x0 > last.x0 &&
              w.x0 - last.x1 < 60,
          )
          .sort((a, b) => a.x0 - b.x0)[0];
        if (!next || !sameToken(next.text, token)) {
          ok = false;
          break;
        }
        last = next;
      }
      if (!ok) continue;
      found.push({
        key,
        x0: start.x0,
        y0: start.y0,
        h: lineHeight,
        right: Number.POSITIVE_INFINITY,
      });
    }
  }
  return found;
}

/** Escolhe uma ocorrência por rótulo e calcula o limite direito de cada caixa. */
function resolveLabels(all: Label[]): Map<LabelKey, Label> {
  const logradouro = all.find((l) => l.key === "logradouro");
  const pick = (key: LabelKey): Label | undefined => {
    const candidates = all.filter((l) => l.key === key);
    if (key === "numero") {
      // "NÚMERO DE INSCRIÇÃO" também casa; o do endereço fica na linha do LOGRADOURO.
      return logradouro
        ? candidates.find((l) => Math.abs(l.y0 - logradouro.y0) < 15)
        : undefined;
    }
    if (key === "situacao") {
      // "DATA DA SITUAÇÃO CADASTRAL" também casa; vale o mais à esquerda.
      return candidates.sort((a, b) => a.x0 - b.x0)[0];
    }
    return candidates.sort((a, b) => a.y0 - b.y0)[0];
  };

  const chosen = new Map<LabelKey, Label>();
  for (const key of new Set(LABELS.map((l) => l.key))) {
    if (key === "limite") continue;
    const label = pick(key);
    if (label) chosen.set(key, label);
  }

  // Limites: todo rótulo (inclusive os de "limite") delimita os vizinhos.
  const everyLabel = [
    ...chosen.values(),
    ...all.filter((l) => l.key === "limite"),
  ];
  for (const label of everyLabel) {
    const neighbor = everyLabel
      .filter(
        (other) =>
          other !== label &&
          Math.abs(other.y0 - label.y0) < label.h * 0.8 &&
          other.x0 > label.x0 + 5,
      )
      .sort((a, b) => a.x0 - b.x0)[0];
    label.right = neighbor ? neighbor.x0 - 5 : Number.POSITIVE_INFINITY;
  }
  return chosen;
}

function readField(
  words: OcrWord[],
  label: Label | undefined,
  everyLabel: Label[],
): string {
  if (!label) return "";

  const below = everyLabel
    .filter(
      (other) =>
        other !== label &&
        other.y0 > label.y0 + label.h * 1.5 &&
        other.x0 < label.right &&
        other.right > label.x0,
    )
    .sort((a, b) => a.y0 - b.y0)[0];
  // Nenhum campo do cartão tem mais de ~2 linhas: o teto vale mesmo se o próximo rótulo não for
  // reconhecido (ou estiver longe).
  const maxBottom = label.y0 + label.h * 4;
  const bottom = below ? Math.min(below.y0 - 2, maxBottom) : maxBottom;
  const top = label.y0 + label.h * 0.6;

  const inside = words.filter(
    (w) =>
      w.conf >= MIN_CONF &&
      w.y0 > top &&
      w.y0 < bottom &&
      w.x0 >= label.x0 - 8 &&
      w.x0 < label.right,
  );

  // Agrupa em linhas (campos como Bairro e Nome quebram em duas) e junta na ordem de leitura.
  const lines: OcrWord[][] = [];
  for (const word of inside.sort((a, b) => a.y0 - b.y0)) {
    const line = lines.find((l) => Math.abs(l[0].y0 - word.y0) < label.h * 0.7);
    if (line) line.push(word);
    else lines.push([word]);
  }
  return lines
    .map((line) =>
      line
        .sort((a, b) => a.x0 - b.x0)
        .map((w) => w.text)
        .join(" "),
    )
    .join(" ")
    .replace(/\s+/g, " ")
    .trim();
}

/** Campo não informado no documento vem como "********" (ou vazio). */
const isBlank = (value: string) => !/[A-Za-z0-9]/.test(value);

function extractCnpj(words: OcrWord[]): string {
  for (const word of words) {
    const clean = word.text.toUpperCase().replace(/[^0-9A-Z]/g, "");
    // Aceita ponto no lugar do hífen final ("0001.46"): erro comum do OCR.
    if (
      clean.length === 14 &&
      /^[0-9A-Z]{12}\d{2}$/.test(clean) &&
      /[./-]/.test(word.text)
    ) {
      return clean;
    }
  }
  return "";
}

export function parseCartaoCnpj(allWords: OcrWord[]): CartaoCnpjResultado {
  const words = allWords.filter((w) => w.text.trim());
  const text = words.map((w) => normalize(w.text)).join(" ");
  const resolved = findLabels(words, medianLineHeight(words));
  const labels = resolveLabels(resolved);
  const every = [
    ...labels.values(),
    ...resolved.filter((l) => l.key === "limite"),
  ];

  const read = (key: LabelKey) => {
    const value = readField(words, labels.get(key), every);
    return isBlank(value) ? "" : value;
  };

  const avisos: string[] = [];
  const cnpj = extractCnpj(words);

  const emailMatch = read("email").match(
    /[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}/,
  );
  const telefoneMatch = read("telefone").match(/\(?\d{2}\)?\s*\d{4,5}-?\d{4}/);
  const cepMatch = read("cep").match(/\d{2}\.?\d{3}-?\d{3}/);
  const uf = read("uf")
    .toUpperCase()
    .replace(/[^A-Z]/g, "");

  const dados: CartaoCnpjDados = {
    nome: read("empresarial"),
    apelido: read("fantasia"),
    cpfCnpj: cnpj,
    email: emailMatch ? emailMatch[0].toLowerCase() : "",
    telefone: telefoneMatch ? telefoneMatch[0] : "",
    cep: cepMatch ? cepMatch[0].replace(/\D/g, "") : "",
    endereco: read("logradouro"),
    numero: read("numero"),
    complemento: read("complemento"),
    bairro: read("bairro"),
    cidade: read("municipio"),
    estado: UFS.has(uf) ? uf : "",
  };

  const reconheceuCartao =
    text.includes("CADASTRO NACIONAL") ||
    text.includes("COMPROVANTE DE INSCRI");
  const preenchidos = Object.values(dados).filter(Boolean).length;
  if (!cnpj && (!reconheceuCartao || preenchidos < 3)) {
    throw new CartaoCnpjNaoReconhecidoError();
  }

  if (!cnpj) {
    avisos.push("Não foi possível ler o número do CNPJ. Preencha manualmente.");
  } else if (!validarCPFouCNPJ(cnpj)) {
    avisos.push(
      "O CNPJ lido não é válido (dígito verificador). Confira com o documento.",
    );
  }

  if (dados.bairro.length > BAIRRO_MAX_LENGTH) {
    avisos.push(
      `O bairro do documento passa de ${BAIRRO_MAX_LENGTH} caracteres (limite do boleto) e será cortado. Abrevie se precisar.`,
    );
  }

  const situacao = read("situacao");
  if (situacao && !normalize(situacao).startsWith("ATIVA")) {
    avisos.push(`A situação cadastral do documento é "${situacao}".`);
  }

  if (
    dados.email === "" &&
    labels.has("email") &&
    !isBlank(readField(words, labels.get("email"), every))
  ) {
    avisos.push(
      "O e-mail do documento não foi reconhecido. Digite manualmente.",
    );
  }

  return { dados, avisos };
}
