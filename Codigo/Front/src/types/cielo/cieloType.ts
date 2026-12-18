/** Resposta de GET /api/recebimentos-cartao. Dinheiro sempre em centavos inteiros. */

export interface CieloAviso {
  codigo: string;
  mensagem: string;
}

export interface CieloCarga {
  estabelecimento: string;
  historicoInicio: string | null;
  historicoFim: string | null;
  hojeData: string | null;
  hojeAteHora: string | null;
  /** ISO com fuso, ex.: 2026-12-13T16:53:00-03:00 (a parte local já é horário de Brasília). */
  atualizadoEm: string;
  avisos: CieloAviso[];
}

export interface CieloResumo {
  vendidoBrutoCent: number;
  /** Positivo (a tela mostra com o sinal de menos). */
  taxasCent: number;
  percentualTaxa: number;
  liquidoCent: number;
  liquidoEstimadoCent: number;
  qtdVendas: number;
  jaCaiuCent: number;
  aindaVaiCairCent: number;
  amanha: { data: string; liquidoCent: number };
  proximoPagamento: { data: string; liquidoCent: number } | null;
}

export interface CieloLinha {
  dataPagamento: string;
  forma: string;
  formaRotulo: string;
  estimado: boolean;
  qtdVendas: number;
  diasVenda: { data: string; qtd: number }[];
  vendasTexto: string;
  brutoCent: number;
  /** Negativo ou zero. */
  taxaCent: number;
  liquidoCent: number;
}

export interface CieloDataPagamento {
  data: string;
  rotulo: "hoje" | "amanha" | null;
  brutoCent: number;
  taxaCent: number;
  liquidoCent: number;
  linhas: CieloLinha[];
}

export interface CieloJaCaiu {
  totalLiquidoCent: number;
  brutoCent: number;
  taxaCent: number;
  linhas: CieloLinha[];
}

export interface CieloRecusada {
  vendaId: number;
  data: string;
  hora: string;
  formaRotulo: string;
  bandeira: string | null;
  valorCent: number;
  motivo: string | null;
  nsu: string;
  refeita: boolean;
  refeitaPor: {
    data: string;
    hora: string;
    formaRotulo: string;
    valorCent: number;
  } | null;
}

export interface CieloCancelamento {
  dataVenda: string;
  hora: string;
  formaRotulo: string;
  valorCent: number;
  status: string;
  motivo: string | null;
  canceladoEm: string | null;
}

export interface CieloRecebimentos {
  carga: CieloCarga | null;
  hoje: string;
  resumo: CieloResumo | null;
  datas: CieloDataPagamento[];
  jaCaiu: CieloJaCaiu | null;
  atencao: {
    recusadasSemNovaVenda: CieloRecusada[];
    cancelamentos: CieloCancelamento[];
    outros: string[];
  } | null;
  recusadas: CieloRecusada[];
}

export interface CieloImportacaoResponse {
  mensagem: string;
  arquivos: number;
  vendasAprovadas: number;
  vendasRecusadas: number;
  periodoInicio: string | null;
  periodoFim: string | null;
  avisos: CieloAviso[];
}

/** O envio apagaria um período maior que o novo: precisa confirmar. */
export interface CieloPrecisaConfirmar {
  precisaConfirmar: true;
  mensagem: string;
}

export class CieloEnvioError extends Error {
  erros: string[];

  constructor(mensagem: string, erros: string[] = []) {
    super(mensagem);
    this.name = "CieloEnvioError";
    this.erros = erros;
  }
}
