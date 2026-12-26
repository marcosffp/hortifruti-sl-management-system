package com.hortifruti.sl.hortifruti.service.cielo;

import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Monta CSVs no formato do portal da Cielo (Windows-1252, ';', texto antes da tabela). */
final class CieloCsv {

  static final String CABECALHO_A =
      "Data da venda;Hora da venda;Estabelecimento;Forma de pagamento;Bandeira;Valor bruto;"
          + "Valor Taxa/Tarifa;Valor líquido;Status da venda;Tipo de lançamento;Motivo;"
          + "Data do lançamento;Data prevista do pagamento;Código de autorização;NSU/DOC;"
          + "Código da venda;TID;Origem do cartão;ID Pix;TxID;ID de pagamento Pix;ID recorrência;"
          + "Número do cartão;Número do pedido;Nota fiscal;Número do lote;Canal da venda;Modalidade;"
          + "Tipo de captura;Número da máquina;Total de taxas;Taxa administrativa (MDR);"
          + "Taxa do prazo de recebimento;Valor da taxa administrativa (MDR);"
          + "Valor da taxa do prazo de recebimento;Valor do saque;Valor do troco;Origem do valor;"
          + "Documento de origem;Instituição de origem;Destino do valor;Documento de destino;"
          + "Instituição de destino;ID recorrência;Parcelado cliente";

  static final String CABECALHO_B =
      "Data da venda;Hora da venda;Estabelecimento;CPF/CNPJ do estabelecimento;Forma de pagamento;"
          + "Quantidade total de parcelas;Bandeira;Valor bruto;Status da venda;Motivo;Canal da venda;"
          + "Tipo de captura;Número da máquina;NSU/DOC;Código de autorização;Número do cartão;"
          + "Número do pedido;TID;ID Pix;TxID;Nota fiscal;Origem do valor;Documento de origem;"
          + "Instituição de origem;Destino do valor;Documento de destino;Instituição de destino;"
          + "Parcelado cliente";

  private CieloCsv() {}

  /** Linha do histórico. Campos não informados ficam vazios. */
  static String linhaA(String... pares) {
    return linha(CABECALHO_A, pares);
  }

  static String linhaB(String... pares) {
    return linha(CABECALHO_B, pares);
  }

  private static String linha(String cabecalho, String... pares) {
    String[] cols = cabecalho.split(";", -1);
    Map<String, String> valores = new LinkedHashMap<>();
    for (int i = 0; i < pares.length; i += 2) {
      valores.put(pares[i], pares[i + 1]);
    }
    List<String> out = new ArrayList<>();
    for (String c : cols) {
      out.add(valores.getOrDefault(c, ""));
    }
    return String.join(";", out);
  }

  /** Venda aprovada do histórico com valores coerentes. */
  static String vendaA(
      String data,
      String hora,
      String forma,
      String bruto,
      String taxa,
      String liquido,
      String prevista,
      String nsu) {
    return linhaA(
        "Data da venda",
        data,
        "Hora da venda",
        hora,
        "Estabelecimento",
        "1091606460",
        "Forma de pagamento",
        forma,
        "Bandeira",
        "Visa",
        "Valor bruto",
        bruto,
        "Valor Taxa/Tarifa",
        taxa,
        "Valor líquido",
        liquido,
        "Status da venda",
        "Aprovada",
        "Data prevista do pagamento",
        prevista,
        "NSU/DOC",
        nsu,
        "Parcelado cliente",
        "Não");
  }

  static String recusadaA(String data, String hora, String forma, String bruto, String nsu) {
    return linhaA(
        "Data da venda",
        data,
        "Hora da venda",
        hora,
        "Estabelecimento",
        "1091606460",
        "Forma de pagamento",
        forma,
        "Bandeira",
        "Mastercard",
        "Valor bruto",
        bruto,
        "Valor Taxa/Tarifa",
        "0,00",
        "Valor líquido",
        "0,00",
        "Status da venda",
        "Não aprovada",
        "Data prevista do pagamento",
        "01/01/1001",
        "NSU/DOC",
        nsu);
  }

  static String vendaB(String data, String hora, String forma, String bruto, String nsu) {
    return linhaB(
        "Data da venda",
        data,
        "Hora da venda",
        hora,
        "Estabelecimento",
        "1091606460",
        "Forma de pagamento",
        forma,
        "Bandeira",
        "Visa",
        "Valor bruto",
        bruto,
        "Status da venda",
        "Aprovada",
        "NSU/DOC",
        nsu,
        "Parcelado cliente",
        "Não");
  }

  static String recusadaB(String data, String hora, String forma, String bruto, String nsu) {
    return linhaB(
        "Data da venda",
        data,
        "Hora da venda",
        hora,
        "Estabelecimento",
        "1091606460",
        "Forma de pagamento",
        forma,
        "Bandeira",
        "Mastercard",
        "Valor bruto",
        bruto,
        "Status da venda",
        "Não aprovada",
        "Motivo",
        "Não autorizada",
        "NSU/DOC",
        nsu);
  }

  /** Arquivo do histórico com totalizador calculado a partir de {@code qtd/bruto/taxa/liquido}. */
  static byte[] historico(String periodo, String totalizador, String... linhas) {
    StringBuilder sb = new StringBuilder();
    sb.append("Ouvidoria\r\n0800 570 2288 (todas as localidades)\r\n");
    sb.append("Informações de acesso\r\nUsuário: TESTE\r\nEstabelecimento: 1091606460\r\n");
    sb.append("Detalhado de vendas Cielo\r\nFiltros:\r\n");
    sb.append("Data da venda: ").append(periodo).append("\r\n");
    sb.append("Estabelecimento: Todos os Estabelecimentos\r\n");
    if (totalizador != null) {
      sb.append("Totalizador\r\n")
          .append("Quantidade de vendas;Valor bruto;Taxa/tarifa;Valor líquido\r\n")
          .append(totalizador)
          .append("\r\n");
    }
    sb.append(CABECALHO_A).append("\r\n");
    for (String l : linhas) {
      sb.append(l).append("\r\n");
    }
    return sb.toString().getBytes(Charset.forName("windows-1252"));
  }

  static byte[] hoje(String periodo, String horaFiltro, String totalizador, String... linhas) {
    StringBuilder sb = new StringBuilder();
    sb.append("Ouvidoria\r\nInformações de acesso\r\nEstabelecimento: 1091606460\r\n");
    sb.append("Detalhado de vendas\r\nFiltros:\r\n");
    sb.append("Data da venda: ").append(periodo).append("\r\n");
    if (horaFiltro != null) {
      sb.append("Hora da venda: ").append(horaFiltro).append("\r\n");
    }
    if (totalizador != null) {
      sb.append("Totalizador\r\nQuantidade de vendas;Valor bruto\r\n")
          .append(totalizador)
          .append("\r\n");
    }
    sb.append(CABECALHO_B).append("\r\n");
    for (String l : linhas) {
      sb.append(l).append("\r\n");
    }
    return sb.toString().getBytes(Charset.forName("windows-1252"));
  }
}
