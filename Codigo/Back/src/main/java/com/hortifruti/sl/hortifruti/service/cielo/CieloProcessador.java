package com.hortifruti.sl.hortifruti.service.cielo;

import com.hortifruti.sl.hortifruti.dto.cielo.CieloErro;
import com.hortifruti.sl.hortifruti.model.cielo.CieloAlertaTipo;
import com.hortifruti.sl.hortifruti.model.cielo.CieloFormaCategoria;
import com.hortifruti.sl.hortifruti.model.cielo.CieloOrigem;
import com.hortifruti.sl.hortifruti.model.cielo.CieloRecebimento;
import com.hortifruti.sl.hortifruti.model.cielo.CieloStatusCategoria;
import com.hortifruti.sl.hortifruti.model.cielo.CieloVenda;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * Regras de negócio da seção 7, sem acesso a banco: recebe os arquivos já lidos e devolve tudo
 * calculado. Todo dinheiro em centavos inteiros; a única divisão é a estimativa de taxa
 * (BigDecimal, meia para cima).
 */
@Component
@RequiredArgsConstructor
public class CieloProcessador {

  private static final DateTimeFormatter DD_MM = DateTimeFormatter.ofPattern("dd/MM");
  private static final DateTimeFormatter HH_MM = DateTimeFormatter.ofPattern("HH:mm");
  private static final LocalTime FIM_DO_DIA = LocalTime.of(23, 59);

  /** A taxa média usa só as vendas dos últimos 30 dias do período coberto. */
  private static final int JANELA_TAXA_DIAS = 30;

  private final CieloCalendario calendario;

  /**
   * @param arquivos arquivos já lidos SEM erro
   * @param hoje data atual (America/Sao_Paulo), injetada para teste
   */
  public CieloResultadoCalculo processar(List<CieloArquivoLido> arquivos, LocalDate hoje) {
    List<CieloErro> erros = new ArrayList<>();
    List<CieloAviso> avisos = new ArrayList<>();
    List<CieloResultadoCalculo.Alerta> alertas = new ArrayList<>();

    // ---- E08: um estabelecimento por envio ----
    Set<String> estabs = new HashSet<>();
    for (CieloArquivoLido a : arquivos) {
      a.linhas().forEach(l -> estabs.add(l.venda().getEstabelecimento()));
      if (a.linhas().isEmpty() && a.estabelecimentoCabecalho() != null) {
        estabs.add(a.estabelecimentoCabecalho());
      }
    }
    if (estabs.size() > 1) {
      erros.add(
          new CieloErro(
              "E08",
              "Os arquivos são de estabelecimentos diferentes. Envie um estabelecimento por vez."));
      return CieloResultadoCalculo.comErros(erros);
    }
    String estabelecimento = estabs.isEmpty() ? null : estabs.iterator().next();

    // ---- Consolida por tipo (E07 se a mesma venda vier com valores diferentes) ----
    Map<String, CieloArquivoLido.Linha> historico = new LinkedHashMap<>();
    Map<String, CieloArquivoLido.Linha> hojeMap = new LinkedHashMap<>();
    for (CieloArquivoLido a : arquivos) {
      Map<String, CieloArquivoLido.Linha> alvo =
          a.tipo() == CieloArquivoTipo.HISTORICO ? historico : hojeMap;
      for (CieloArquivoLido.Linha l : a.linhas()) {
        CieloArquivoLido.Linha existente = alvo.putIfAbsent(l.venda().chave(), l);
        if (existente != null && !mesmaVenda(existente.venda(), l.venda())) {
          erros.add(
              new CieloErro(
                  "E07",
                  "A venda NSU "
                      + l.venda().getNsu()
                      + " aparece em dois arquivos com valores diferentes. Envie apenas um deles."));
        }
      }
    }
    if (!erros.isEmpty()) {
      return CieloResultadoCalculo.comErros(erros);
    }

    // ---- Dias cobertos pelo histórico (pelo período do cabeçalho, mesmo sem vendas no dia) ----
    Set<LocalDate> diasHistorico = new HashSet<>();
    LocalDate histIni = null;
    LocalDate histFim = null;
    for (CieloArquivoLido a : arquivos) {
      if (a.tipo() == CieloArquivoTipo.HISTORICO && a.periodoInicio() != null) {
        a.periodoInicio().datesUntil(a.periodoFim().plusDays(1)).forEach(diasHistorico::add);
        histIni = menor(histIni, a.periodoInicio());
        histFim = maior(histFim, a.periodoFim());
      }
    }

    // ---- D3: histórico prevalece sobre hoje no mesmo dia ----
    List<CieloVenda> vendasHistorico =
        historico.values().stream().map(CieloArquivoLido.Linha::venda).collect(Collectors.toList());
    List<CieloArquivoLido.Linha> hojeMantidas =
        hojeMap.values().stream()
            .filter(l -> !diasHistorico.contains(l.venda().getDataVenda()))
            .collect(Collectors.toList());

    // ---- Avisos dos arquivos de hoje (só dos que de fato contribuem) ----
    LocalDate hojeData = null;
    LocalTime hojeAteHora = null;
    for (CieloArquivoLido a : arquivos) {
      if (a.tipo() != CieloArquivoTipo.HOJE) {
        continue;
      }
      boolean coberto =
          a.periodoInicio() != null
              && a.periodoInicio()
                  .datesUntil(a.periodoFim().plusDays(1))
                  .allMatch(diasHistorico::contains);
      if (coberto) {
        continue;
      }
      hojeData = maior(hojeData, a.periodoFim());
      if (a.horaFimFiltro() != null && a.horaFimFiltro().isBefore(FIM_DO_DIA)) {
        hojeAteHora = a.horaFimFiltro();
        avisos.add(
            new CieloAviso(
                "A01",
                "O relatório de hoje cobre só até "
                    + a.horaFimFiltro().format(HH_MM)
                    + ". Vendas depois desse horário não estão incluídas. "
                    + "Exporte de novo sem filtro de horário."));
      }
      if (a.periodoFim() != null && !a.periodoFim().equals(hoje)) {
        avisos.add(
            new CieloAviso(
                "A03",
                "O relatório \"de hoje\" é de "
                    + a.periodoFim().format(DD_MM)
                    + ", que não é a data de hoje."));
      }
    }
    if (hojeData == null && !hojeMantidas.isEmpty()) {
      hojeData =
          hojeMantidas.stream().map(l -> l.venda().getDataVenda()).max(LocalDate::compareTo).get();
    }

    // ---- A02: dias sem cobertura entre os períodos enviados ----
    avisos.addAll(lacunas(arquivos));

    // ---- Totalizador ausente: informativo ----
    for (CieloArquivoLido a : arquivos) {
      if (!a.temTotalizador()) {
        avisos.add(
            new CieloAviso(
                "INFO",
                "O arquivo \""
                    + a.nome()
                    + "\" não tem totalizador; a conferência de totais foi pulada."));
      }
    }

    // ---- D6: estima taxa e data das vendas de hoje ----
    Map<CieloFormaCategoria, long[]> taxaMedia = taxaMediaPorForma(vendasHistorico, histFim);
    List<CieloVenda> vendasHoje = new ArrayList<>();
    Set<String> formasSemHistorico = new java.util.LinkedHashSet<>();
    for (CieloArquivoLido.Linha l : hojeMantidas) {
      CieloVenda v = l.venda();
      if (v.getStatusCategoria() == CieloStatusCategoria.APROVADA) {
        estimar(v, taxaMedia, alertas, formasSemHistorico);
      }
      vendasHoje.add(v);
    }
    for (String forma : formasSemHistorico) {
      avisos.add(
          new CieloAviso(
              "A04",
              "Sem histórico para estimar a taxa de \""
                  + forma
                  + "\". Essas vendas aparecem sem líquido."));
    }

    // ---- Todas as vendas mantidas ----
    List<CieloVenda> todas = new ArrayList<>(vendasHistorico);
    todas.addAll(vendasHoje);
    Set<CieloVenda> parceladasSet =
        java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
    historico.values().stream()
        .filter(CieloArquivoLido.Linha::parcelada)
        .forEach(l -> parceladasSet.add(l.venda()));
    hojeMantidas.stream()
        .filter(CieloArquivoLido.Linha::parcelada)
        .forEach(l -> parceladasSet.add(l.venda()));

    gerarAlertasDeStatus(todas, parceladasSet, alertas);

    // ---- 7.6: recusadas e "refeita" ----
    List<CieloResultadoCalculo.Recusada> recusadas = calcularRecusadas(todas);

    // ---- 7.3/7.4: recebimentos (somente aprovadas com data e líquido) ----
    List<CieloResultadoCalculo.Recebimento> recebimentos = agrupar(estabelecimento, todas);

    // ---- Período do envio (para confirmação de substituição) ----
    LocalDate periodoIni = null;
    LocalDate periodoFim = null;
    for (CieloArquivoLido a : arquivos) {
      periodoIni = menor(periodoIni, a.periodoInicio());
      periodoFim = maior(periodoFim, a.periodoFim());
    }

    todas.sort(
        Comparator.comparing(CieloVenda::getDataVenda)
            .thenComparing(CieloVenda::getHoraVenda)
            .thenComparing(CieloVenda::getNsu));

    return new CieloResultadoCalculo(
        List.of(),
        estabelecimento,
        todas,
        recusadas,
        recebimentos,
        alertas,
        avisos,
        histIni,
        histFim,
        hojeData,
        hojeAteHora,
        periodoIni,
        periodoFim);
  }

  // ------------------------------------------------------------------------------------------
  // Estimativa (7.7)
  // ------------------------------------------------------------------------------------------

  /**
   * {@code [soma(-taxa), soma(bruto)]} das aprovadas do histórico, por forma, nos últimos 30 dias.
   */
  private Map<CieloFormaCategoria, long[]> taxaMediaPorForma(
      List<CieloVenda> historico, LocalDate fimDoHistorico) {
    LocalDate corte =
        fimDoHistorico == null ? null : fimDoHistorico.minusDays(JANELA_TAXA_DIAS - 1L);
    Map<CieloFormaCategoria, long[]> r = new EnumMap<>(CieloFormaCategoria.class);
    for (CieloVenda v : historico) {
      if (v.getStatusCategoria() != CieloStatusCategoria.APROVADA
          || (corte != null && v.getDataVenda().isBefore(corte))) {
        continue;
      }
      long[] acc = r.computeIfAbsent(v.getFormaCategoria(), k -> new long[2]);
      acc[0] += -v.getTaxaCent();
      acc[1] += v.getValorBrutoCent();
    }
    return r;
  }

  private void estimar(
      CieloVenda v,
      Map<CieloFormaCategoria, long[]> taxaMedia,
      List<CieloResultadoCalculo.Alerta> alertas,
      Set<String> formasSemHistorico) {
    CieloFormaCategoria forma = v.getFormaCategoria();
    long[] acc = taxaMedia.get(forma);
    boolean temRegra = CieloCalendario.temRegraDePagamento(forma);
    boolean temTaxa = acc != null && acc[1] > 0;
    Optional<LocalDate> data =
        temRegra ? calendario.estimarPagamento(forma, v.getDataVenda()) : Optional.empty();

    if (!temRegra || !temTaxa || data.isEmpty()) {
      v.setTaxaCent(0);
      v.setValorLiquidoCent(null);
      v.setDataPrevistaPagamento(null);
      v.setEstimado(true);
      formasSemHistorico.add(v.rotuloForma());
      alertas.add(
          new CieloResultadoCalculo.Alerta(
              CieloAlertaTipo.VENDA_SEM_ESTIMATIVA,
              v,
              "Venda sem estimativa em "
                  + v.getDataVenda().format(DD_MM)
                  + " às "
                  + v.getHoraVenda().format(HH_MM)
                  + ", R$ "
                  + CieloDinheiro.semSimbolo(v.getValorBrutoCent())
                  + " ("
                  + v.rotuloForma()
                  + "). Não há histórico para calcular a taxa e a data. Confira no portal da Cielo."));
      return;
    }
    // taxa = -arredondar_meia_para_cima(bruto × soma(taxa) ÷ soma(bruto)) — uma divisão só.
    long taxaAbs =
        BigDecimal.valueOf(v.getValorBrutoCent())
            .multiply(BigDecimal.valueOf(acc[0]))
            .divide(BigDecimal.valueOf(acc[1]), 0, RoundingMode.HALF_UP)
            .longValueExact();
    v.setTaxaCent(-taxaAbs);
    v.setValorLiquidoCent(v.getValorBrutoCent() - taxaAbs);
    v.setDataPrevistaPagamento(data.get());
    v.setEstimado(true);
  }

  // ------------------------------------------------------------------------------------------
  // Alertas (5.5)
  // ------------------------------------------------------------------------------------------

  private void gerarAlertasDeStatus(
      List<CieloVenda> vendas,
      Set<CieloVenda> parceladas,
      List<CieloResultadoCalculo.Alerta> alertas) {
    Map<String, Integer> formasDesconhecidas = new TreeMap<>();
    for (CieloVenda v : vendas) {
      String quando = v.getDataVenda().format(DD_MM) + " às " + v.getHoraVenda().format(HH_MM);
      String valor = "R$ " + CieloDinheiro.semSimbolo(v.getValorBrutoCent());
      if (parceladas.contains(v) && v.getStatusCategoria() == CieloStatusCategoria.OUTRO) {
        alertas.add(
            new CieloResultadoCalculo.Alerta(
                CieloAlertaTipo.VENDA_PARCELADA,
                v,
                "Venda parcelada em "
                    + quando
                    + ", "
                    + valor
                    + ". Vendas parceladas ainda não são calculadas."));
      } else if (v.getStatusCategoria() == CieloStatusCategoria.CANCELADA) {
        alertas.add(
            new CieloResultadoCalculo.Alerta(
                CieloAlertaTipo.CANCELAMENTO,
                v,
                "Venda "
                    + v.getStatus()
                    + " em "
                    + quando
                    + ", "
                    + valor
                    + ". Confira no portal da Cielo."));
      } else if (v.getStatusCategoria() == CieloStatusCategoria.OUTRO) {
        alertas.add(
            new CieloResultadoCalculo.Alerta(
                CieloAlertaTipo.STATUS_NAO_TRATADO,
                v,
                "Venda "
                    + v.getStatus()
                    + " em "
                    + quando
                    + ", "
                    + valor
                    + ". Confira no portal da Cielo."));
      }
      if (v.getStatusCategoria() == CieloStatusCategoria.APROVADA) {
        if (v.getFormaCategoria() == CieloFormaCategoria.OUTRA) {
          formasDesconhecidas.merge(v.getFormaPagamento(), 1, Integer::sum);
        }
        if (v.getOrigem() == CieloOrigem.HISTORICO
            && v.getValorLiquidoCent() != null
            && Math.abs(v.getValorBrutoCent() + v.getTaxaCent() - v.getValorLiquidoCent()) > 1) {
          alertas.add(
              new CieloResultadoCalculo.Alerta(
                  CieloAlertaTipo.DIVERGENCIA_LIQUIDO,
                  v,
                  "Venda NSU "
                      + v.getNsu()
                      + ": o líquido informado pela Cielo difere de bruto menos taxa."));
        }
      }
    }
    formasDesconhecidas.forEach(
        (forma, qtd) ->
            alertas.add(
                new CieloResultadoCalculo.Alerta(
                    CieloAlertaTipo.FORMA_DESCONHECIDA,
                    null,
                    "Forma de pagamento nova: \""
                        + forma
                        + "\" ("
                        + qtd
                        + (qtd == 1 ? " venda" : " vendas")
                        + "). Os valores foram somados como a Cielo informou.")));
  }

  // ------------------------------------------------------------------------------------------
  // Recusadas (7.6)
  // ------------------------------------------------------------------------------------------

  private List<CieloResultadoCalculo.Recusada> calcularRecusadas(List<CieloVenda> todas) {
    Comparator<CieloVenda> porMomento =
        Comparator.comparing(CieloVenda::getDataVenda)
            .thenComparing(CieloVenda::getHoraVenda)
            .thenComparing(CieloVenda::getNsu);
    List<CieloVenda> aprovadas =
        todas.stream()
            .filter(v -> v.getStatusCategoria() == CieloStatusCategoria.APROVADA)
            .sorted(porMomento)
            .collect(Collectors.toList());
    List<CieloResultadoCalculo.Recusada> r = new ArrayList<>();
    todas.stream()
        .filter(v -> v.getStatusCategoria() == CieloStatusCategoria.RECUSADA)
        .sorted(porMomento)
        .forEach(
            rec -> {
              CieloVenda refeita =
                  aprovadas.stream()
                      .filter(a -> a.getValorBrutoCent() == rec.getValorBrutoCent())
                      .filter(a -> !momento(a).isBefore(momento(rec)))
                      .filter(
                          a ->
                              a.getDataVenda().equals(rec.getDataVenda())
                                  || a.getDataVenda().equals(rec.getDataVenda().plusDays(1)))
                      .findFirst()
                      .orElse(null);
              r.add(new CieloResultadoCalculo.Recusada(rec, refeita));
            });
    return r;
  }

  private static java.time.LocalDateTime momento(CieloVenda v) {
    return java.time.LocalDateTime.of(v.getDataVenda(), v.getHoraVenda());
  }

  // ------------------------------------------------------------------------------------------
  // Recebimentos (5.3)
  // ------------------------------------------------------------------------------------------

  private record ChaveRecebimento(
      LocalDate data, CieloFormaCategoria forma, String rotulo, boolean estimado) {}

  private List<CieloResultadoCalculo.Recebimento> agrupar(
      String estabelecimento, List<CieloVenda> todas) {
    Map<ChaveRecebimento, CieloRecebimento> grupos = new LinkedHashMap<>();
    Map<ChaveRecebimento, Map<LocalDate, Integer>> dias = new LinkedHashMap<>();
    for (CieloVenda v : todas) {
      if (v.getStatusCategoria() != CieloStatusCategoria.APROVADA
          || v.getDataPrevistaPagamento() == null
          || v.getValorLiquidoCent() == null) {
        continue;
      }
      ChaveRecebimento k =
          new ChaveRecebimento(
              v.getDataPrevistaPagamento(), v.getFormaCategoria(), v.rotuloForma(), v.isEstimado());
      CieloRecebimento g =
          grupos.computeIfAbsent(
              k,
              x ->
                  CieloRecebimento.builder()
                      .estabelecimento(estabelecimento)
                      .dataPagamento(x.data())
                      .formaCategoria(x.forma())
                      .formaRotulo(x.rotulo())
                      .estimado(x.estimado())
                      .build());
      g.setQtdVendas(g.getQtdVendas() + 1);
      g.setBrutoCent(g.getBrutoCent() + v.getValorBrutoCent());
      g.setTaxaCent(g.getTaxaCent() + v.getTaxaCent());
      g.setLiquidoCent(g.getLiquidoCent() + v.getValorLiquidoCent());
      dias.computeIfAbsent(k, x -> new TreeMap<>()).merge(v.getDataVenda(), 1, Integer::sum);
    }
    List<CieloResultadoCalculo.Recebimento> r = new ArrayList<>();
    grupos.forEach((k, g) -> r.add(new CieloResultadoCalculo.Recebimento(g, dias.get(k))));
    return r;
  }

  // ------------------------------------------------------------------------------------------
  // Utilidades
  // ------------------------------------------------------------------------------------------

  /** A02: dias, dentro do intervalo enviado, que nenhum arquivo cobre. */
  private List<CieloAviso> lacunas(List<CieloArquivoLido> arquivos) {
    Set<LocalDate> cobertos = new HashSet<>();
    LocalDate ini = null;
    LocalDate fim = null;
    for (CieloArquivoLido a : arquivos) {
      if (a.periodoInicio() == null) {
        continue;
      }
      a.periodoInicio().datesUntil(a.periodoFim().plusDays(1)).forEach(cobertos::add);
      ini = menor(ini, a.periodoInicio());
      fim = maior(fim, a.periodoFim());
    }
    List<CieloAviso> r = new ArrayList<>();
    if (ini == null) {
      return r;
    }
    LocalDate inicioFalta = null;
    for (LocalDate d = ini; !d.isAfter(fim.plusDays(1)); d = d.plusDays(1)) {
      boolean falta = !d.isAfter(fim) && !cobertos.contains(d);
      if (falta && inicioFalta == null) {
        inicioFalta = d;
      } else if (!falta && inicioFalta != null) {
        LocalDate ultimo = d.minusDays(1);
        r.add(
            new CieloAviso(
                "A02",
                inicioFalta.equals(ultimo)
                    ? "Faltam dados de " + inicioFalta.format(DD_MM) + "."
                    : "Faltam dados de "
                        + inicioFalta.format(DD_MM)
                        + " a "
                        + ultimo.format(DD_MM)
                        + "."));
        inicioFalta = null;
      }
    }
    return r;
  }

  private static boolean mesmaVenda(CieloVenda a, CieloVenda b) {
    return a.getHoraVenda().equals(b.getHoraVenda())
        && a.getValorBrutoCent() == b.getValorBrutoCent()
        && a.getTaxaCent() == b.getTaxaCent()
        && java.util.Objects.equals(a.getValorLiquidoCent(), b.getValorLiquidoCent())
        && a.getStatus().equals(b.getStatus())
        && java.util.Objects.equals(a.getDataPrevistaPagamento(), b.getDataPrevistaPagamento());
  }

  private static LocalDate menor(LocalDate a, LocalDate b) {
    return a == null ? b : b == null ? a : (b.isBefore(a) ? b : a);
  }

  private static LocalDate maior(LocalDate a, LocalDate b) {
    return a == null ? b : b == null ? a : (b.isAfter(a) ? b : a);
  }
}
