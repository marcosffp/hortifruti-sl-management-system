package com.hortifruti.sl.hortifruti.dto.cielo;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * Resposta de GET /api/recebimentos-cartao. Dinheiro em centavos inteiros (a tela formata). Horas
 * são "HH:mm" e {@code atualizadoEm} é ISO com fuso, para não depender da serialização de
 * java.time.
 */
public record CieloRecebimentosResponse(
    Carga carga,
    LocalDate hoje,
    Resumo resumo,
    List<DataPagamento> datas,
    JaCaiu jaCaiu,
    Atencao atencao,
    List<Recusada> recusadas) {

  public record Aviso(String codigo, String mensagem) {}

  public record Carga(
      String estabelecimento,
      LocalDate historicoInicio,
      LocalDate historicoFim,
      LocalDate hojeData,
      String hojeAteHora,
      String atualizadoEm,
      List<Aviso> avisos) {}

  public record Resumo(
      long vendidoBrutoCent,
      long taxasCent,
      BigDecimal percentualTaxa,
      long liquidoCent,
      long liquidoEstimadoCent,
      long qtdVendas,
      long jaCaiuCent,
      long aindaVaiCairCent,
      Amanha amanha,
      Proximo proximoPagamento) {}

  public record Amanha(LocalDate data, long liquidoCent) {}

  public record Proximo(LocalDate data, long liquidoCent) {}

  public record DiaVenda(LocalDate data, int qtd) {}

  /** Uma linha por forma × exato/estimado (nunca mistura formas). */
  public record Linha(
      LocalDate dataPagamento,
      String forma,
      String formaRotulo,
      boolean estimado,
      int qtdVendas,
      List<DiaVenda> diasVenda,
      String vendasTexto,
      long brutoCent,
      long taxaCent,
      long liquidoCent) {}

  /** {@code rotulo}: "hoje", "amanha" ou nulo. */
  public record DataPagamento(
      LocalDate data,
      String rotulo,
      long brutoCent,
      long taxaCent,
      long liquidoCent,
      List<Linha> linhas) {}

  public record JaCaiu(long totalLiquidoCent, long brutoCent, long taxaCent, List<Linha> linhas) {}

  public record Atencao(
      List<Recusada> recusadasSemNovaVenda,
      List<Cancelamento> cancelamentos,
      List<String> outros) {}

  public record Cancelamento(
      LocalDate dataVenda,
      String hora,
      String formaRotulo,
      long valorCent,
      String status,
      String motivo,
      LocalDate canceladoEm) {}

  public record RefeitaPor(LocalDate data, String hora, String formaRotulo, long valorCent) {}

  public record Recusada(
      Long vendaId,
      LocalDate data,
      String hora,
      String formaRotulo,
      String bandeira,
      long valorCent,
      String motivo,
      String nsu,
      boolean refeita,
      RefeitaPor refeitaPor) {}
}
