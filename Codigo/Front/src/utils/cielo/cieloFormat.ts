/**
 * Formatação da tela de recebimentos de cartão. Dinheiro chega em centavos inteiros e é
 * formatado sem passar por ponto flutuante; datas chegam como "aaaa-mm-dd" e são fatiadas como
 * texto (nada de `new Date("aaaa-mm-dd")`, que interpreta em UTC e pode voltar um dia).
 */

const MENOS = "−"; // sinal de menos tipográfico

const DIAS_DA_SEMANA = [
  "domingo",
  "segunda",
  "terça",
  "quarta",
  "quinta",
  "sexta",
  "sábado",
];

/** 1558126 -> "15.581,26". Sem "R$": para tabelas, onde o cabeçalho informa a moeda. */
export function centavosSemSimbolo(centavos: number): string {
  const abs = Math.abs(centavos);
  const inteiro = Math.floor(abs / 100).toLocaleString("pt-BR");
  const resto = String(abs % 100).padStart(2, "0");
  return `${inteiro},${resto}`;
}

/** 1558126 -> "R$ 15.581,26"; negativos: "−R$ 1,00". */
export function centavosParaReais(centavos: number): string {
  return `${centavos < 0 ? MENOS : ""}R$ ${centavosSemSimbolo(centavos)}`;
}

/** Taxa em tabela: sempre com sinal de menos ("−205,19"; zero fica "0,00"). */
export function taxaEmTabela(taxaCent: number): string {
  const valor = centavosSemSimbolo(taxaCent);
  return taxaCent === 0 ? valor : `${MENOS}${valor}`;
}

/** Valor positivo de taxa com sinal de menos: "− R$ 440,17". */
export function taxaComMenos(taxasCent: number): string {
  return taxasCent === 0
    ? "R$ 0,00"
    : `${MENOS} R$ ${centavosSemSimbolo(taxasCent)}`;
}

/** 2.82 -> "2,82%". */
export function percentual(valor: number): string {
  return `${valor.toLocaleString("pt-BR", {
    minimumFractionDigits: 2,
    maximumFractionDigits: 2,
  })}%`;
}

/** "2026-12-14" -> "14/12". */
export function diaMes(iso: string): string {
  const [, mes, dia] = iso.split("-");
  return `${dia}/${mes}`;
}

/** "2026-12-14" -> "segunda" (calendário local, sem fuso). */
export function diaDaSemana(iso: string): string {
  const [ano, mes, dia] = iso.split("-").map(Number);
  return DIAS_DA_SEMANA[new Date(ano, mes - 1, dia).getDay()];
}

function primeiraMaiuscula(texto: string): string {
  return texto.charAt(0).toUpperCase() + texto.slice(1);
}

/** "Segunda 14/12" (inicial maiúscula). */
export function diaSemanaEData(iso: string): string {
  return primeiraMaiuscula(`${diaDaSemana(iso)} ${diaMes(iso)}`);
}

/** "Amanhã, segunda 14/12" (minúsculo no meio). */
export function tituloAmanha(iso: string): string {
  return `Amanhã, ${diaDaSemana(iso)} ${diaMes(iso)}`;
}

/** Intervalo curto: "06 a 10/12", ou "12/12" se for um dia só. */
export function intervaloCurto(inicioIso: string, fimIso: string): string {
  if (inicioIso === fimIso) {
    return diaMes(fimIso);
  }
  const [, mesIni, diaIni] = inicioIso.split("-");
  const [, mesFim] = fimIso.split("-");
  return mesIni === mesFim
    ? `${diaIni} a ${diaMes(fimIso)}`
    : `${diaMes(inicioIso)} a ${diaMes(fimIso)}`;
}

/**
 * "atualizado hoje às 16:53" / "atualizado em 12/12 às 16:53". O texto vem com fuso
 * ("2026-12-13T16:53:00-03:00") e a parte local já é horário de Brasília.
 */
export function atualizadoEm(atualizadoIso: string, hojeIso: string): string {
  const data = atualizadoIso.slice(0, 10);
  const hora = atualizadoIso.slice(11, 16);
  return data === hojeIso
    ? `atualizado hoje às ${hora}`
    : `atualizado em ${diaMes(data)} às ${hora}`;
}

export function menorData(...datas: (string | null)[]): string | null {
  const validas = datas.filter((d): d is string => d !== null);
  return validas.length ? validas.reduce((a, b) => (b < a ? b : a)) : null;
}

export function maiorData(...datas: (string | null)[]): string | null {
  const validas = datas.filter((d): d is string => d !== null);
  return validas.length ? validas.reduce((a, b) => (b > a ? b : a)) : null;
}
