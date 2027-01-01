package com.hortifruti.sl.hortifruti.service.cielo;

import com.hortifruti.sl.hortifruti.dto.cielo.CieloRecebimentosResponse;
import com.hortifruti.sl.hortifruti.dto.cielo.CieloRecebimentosResponse.Amanha;
import com.hortifruti.sl.hortifruti.dto.cielo.CieloRecebimentosResponse.Atencao;
import com.hortifruti.sl.hortifruti.dto.cielo.CieloRecebimentosResponse.Cancelamento;
import com.hortifruti.sl.hortifruti.dto.cielo.CieloRecebimentosResponse.Carga;
import com.hortifruti.sl.hortifruti.dto.cielo.CieloRecebimentosResponse.DataPagamento;
import com.hortifruti.sl.hortifruti.dto.cielo.CieloRecebimentosResponse.DiaVenda;
import com.hortifruti.sl.hortifruti.dto.cielo.CieloRecebimentosResponse.JaCaiu;
import com.hortifruti.sl.hortifruti.dto.cielo.CieloRecebimentosResponse.Linha;
import com.hortifruti.sl.hortifruti.dto.cielo.CieloRecebimentosResponse.Proximo;
import com.hortifruti.sl.hortifruti.dto.cielo.CieloRecebimentosResponse.RefeitaPor;
import com.hortifruti.sl.hortifruti.dto.cielo.CieloRecebimentosResponse.Resumo;
import com.hortifruti.sl.hortifruti.model.cielo.CieloAlerta;
import com.hortifruti.sl.hortifruti.model.cielo.CieloAlertaTipo;
import com.hortifruti.sl.hortifruti.model.cielo.CieloCarga;
import com.hortifruti.sl.hortifruti.model.cielo.CieloRecebimento;
import com.hortifruti.sl.hortifruti.model.cielo.CieloRecebimentoDiaVenda;
import com.hortifruti.sl.hortifruti.model.cielo.CieloRecusada;
import com.hortifruti.sl.hortifruti.model.cielo.CieloStatusCategoria;
import com.hortifruti.sl.hortifruti.model.cielo.CieloVenda;
import com.hortifruti.sl.hortifruti.repository.cielo.CieloAlertaRepository;
import com.hortifruti.sl.hortifruti.repository.cielo.CieloCargaRepository;
import com.hortifruti.sl.hortifruti.repository.cielo.CieloRecebimentoDiaVendaRepository;
import com.hortifruti.sl.hortifruti.repository.cielo.CieloRecebimentoRepository;
import com.hortifruti.sl.hortifruti.repository.cielo.CieloRecusadaRepository;
import com.hortifruti.sl.hortifruti.repository.cielo.CieloVendaRepository;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Leitura (seção 9). Os resultados já calculados vêm do banco; só "hoje", "amanhã" e "já caiu/ainda
 * vai cair" são calculados AQUI, a cada consulta, com a data atual (D8).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CieloConsultaService {

  private static final DateTimeFormatter HH_MM = DateTimeFormatter.ofPattern("HH:mm");

  private final CieloCargaRepository cargaRepository;
  private final CieloRecebimentoRepository recebimentoRepository;
  private final CieloRecebimentoDiaVendaRepository diaVendaRepository;
  private final CieloVendaRepository vendaRepository;
  private final CieloRecusadaRepository recusadaRepository;
  private final CieloAlertaRepository alertaRepository;
  private final CieloRelogio relogio;

  @Transactional(readOnly = true)
  public CieloRecebimentosResponse consultar() {
    LocalDate hoje = relogio.hoje();
    CieloCarga carga =
        cargaRepository.findAll().stream()
            .min(Comparator.comparing(CieloCarga::getEstabelecimento))
            .orElse(null);
    if (carga == null) {
      return new CieloRecebimentosResponse(null, hoje, null, List.of(), null, null, List.of());
    }
    String estab = carga.getEstabelecimento();
    LocalDate amanha = hoje.plusDays(1);

    List<CieloRecebimento> recebimentos =
        recebimentoRepository.findByEstabelecimentoOrderByDataPagamentoAsc(estab);
    Map<Long, List<CieloRecebimentoDiaVenda>> diasPorRecebimento =
        diaVendaRepository
            .findByRecebimentoIdIn(
                recebimentos.stream().map(CieloRecebimento::getId).collect(Collectors.toSet()))
            .stream()
            .collect(Collectors.groupingBy(CieloRecebimentoDiaVenda::getRecebimentoId));

    List<Linha> linhas = new ArrayList<>();
    for (CieloRecebimento r : recebimentos) {
      List<CieloRecebimentoDiaVenda> dias =
          diasPorRecebimento.getOrDefault(r.getId(), List.of()).stream()
              .sorted(Comparator.comparing(CieloRecebimentoDiaVenda::getDataVenda))
              .toList();
      linhas.add(
          new Linha(
              r.getDataPagamento(),
              r.getFormaCategoria().name().toLowerCase(),
              r.getFormaRotulo(),
              r.isEstimado(),
              r.getQtdVendas(),
              dias.stream().map(d -> new DiaVenda(d.getDataVenda(), d.getQtd())).toList(),
              CieloTextos.vendasTexto(
                  r.getQtdVendas(),
                  dias.stream().map(CieloRecebimentoDiaVenda::getDataVenda).toList(),
                  hoje),
              r.getBrutoCent(),
              r.getTaxaCent(),
              r.getLiquidoCent()));
    }
    // Exatas antes das estimadas; em cada grupo, maior líquido primeiro.
    Comparator<Linha> ordemLinha =
        Comparator.comparing(Linha::estimado)
            .thenComparing(Linha::liquidoCent, Comparator.reverseOrder());

    // ---- Resumo (7.10) ----
    long bruto = soma(linhas, Linha::brutoCent);
    long taxasNegativas = soma(linhas, Linha::taxaCent);
    long liquido = soma(linhas, Linha::liquidoCent);
    long estimado = linhas.stream().filter(Linha::estimado).mapToLong(Linha::liquidoCent).sum();
    long qtd = linhas.stream().mapToLong(Linha::qtdVendas).sum();
    long jaCaiu =
        linhas.stream()
            .filter(l -> l.dataPagamento().isBefore(hoje))
            .mapToLong(Linha::liquidoCent)
            .sum();
    long aindaVaiCair =
        linhas.stream()
            .filter(l -> !l.dataPagamento().isBefore(hoje))
            .mapToLong(Linha::liquidoCent)
            .sum();
    long liquidoAmanha =
        linhas.stream()
            .filter(l -> l.dataPagamento().equals(amanha))
            .mapToLong(Linha::liquidoCent)
            .sum();
    if (jaCaiu + aindaVaiCair != liquido || bruto + taxasNegativas != liquido) {
      // Invariantes (7.10): se não fecham, é bug (ou líquido da Cielo divergente de bruto − taxa).
      log.error(
          "Recebimentos Cielo não fecham: vendido={} taxas={} líquido={} jaCaiu={} aindaVaiCair={}",
          bruto,
          taxasNegativas,
          liquido,
          jaCaiu,
          aindaVaiCair);
    }
    Proximo proximo = null;
    if (liquidoAmanha == 0) {
      proximo =
          linhas.stream()
              .filter(l -> l.dataPagamento().isAfter(hoje) && l.liquidoCent() > 0)
              .map(Linha::dataPagamento)
              .min(Comparator.naturalOrder())
              .map(
                  d ->
                      new Proximo(
                          d,
                          linhas.stream()
                              .filter(l -> l.dataPagamento().equals(d))
                              .mapToLong(Linha::liquidoCent)
                              .sum()))
              .orElse(null);
    }
    Resumo resumo =
        new Resumo(
            bruto,
            -taxasNegativas,
            CieloDinheiro.percentual(-taxasNegativas, bruto),
            liquido,
            estimado,
            qtd,
            jaCaiu,
            aindaVaiCair,
            new Amanha(amanha, liquidoAmanha),
            proximo);

    // ---- "O que vai cair": datas >= hoje ----
    Map<LocalDate, List<Linha>> porData = new LinkedHashMap<>();
    linhas.stream()
        .filter(l -> !l.dataPagamento().isBefore(hoje))
        .sorted(Comparator.comparing(Linha::dataPagamento))
        .forEach(l -> porData.computeIfAbsent(l.dataPagamento(), k -> new ArrayList<>()).add(l));
    List<DataPagamento> datas = new ArrayList<>();
    porData.forEach(
        (data, ls) -> {
          ls.sort(ordemLinha);
          datas.add(
              new DataPagamento(
                  data,
                  data.equals(hoje) ? "hoje" : data.equals(amanha) ? "amanha" : null,
                  soma(ls, Linha::brutoCent),
                  soma(ls, Linha::taxaCent),
                  soma(ls, Linha::liquidoCent),
                  ls));
        });

    // ---- "Já caiu": datas < hoje ----
    List<Linha> linhasJaCaiu =
        linhas.stream()
            .filter(l -> l.dataPagamento().isBefore(hoje))
            .sorted(Comparator.comparing(Linha::dataPagamento).thenComparing(ordemLinha))
            .toList();
    JaCaiu jaCaiuDto =
        new JaCaiu(
            soma(linhasJaCaiu, Linha::liquidoCent),
            soma(linhasJaCaiu, Linha::brutoCent),
            soma(linhasJaCaiu, Linha::taxaCent),
            linhasJaCaiu);

    // ---- Recusadas e atenção ----
    List<CieloVenda> vendasRecusadas =
        vendaRepository.findByEstabelecimentoAndStatusCategoriaOrderByDataVendaAscHoraVendaAsc(
            estab, CieloStatusCategoria.RECUSADA);
    Map<Long, CieloRecusada> recusadaPorVenda =
        recusadaRepository.findByEstabelecimento(estab).stream()
            .collect(Collectors.toMap(CieloRecusada::getVendaId, Function.identity()));
    Set<Long> idsRefeitas = new HashSet<>();
    recusadaPorVenda
        .values()
        .forEach(
            r -> {
              if (r.getRefeitaPorVendaId() != null) {
                idsRefeitas.add(r.getRefeitaPorVendaId());
              }
            });
    Map<Long, CieloVenda> refeitasPorId =
        idsRefeitas.isEmpty()
            ? Map.of()
            : vendaRepository.findByIdIn(idsRefeitas).stream()
                .collect(Collectors.toMap(CieloVenda::getId, Function.identity()));

    List<CieloRecebimentosResponse.Recusada> recusadas = new ArrayList<>();
    for (CieloVenda v : vendasRecusadas) {
      CieloRecusada info = recusadaPorVenda.get(v.getId());
      boolean refeita = info != null && info.isRefeita();
      RefeitaPor por = null;
      if (refeita && info.getRefeitaPorVendaId() != null) {
        CieloVenda a = refeitasPorId.get(info.getRefeitaPorVendaId());
        if (a != null) {
          por =
              new RefeitaPor(
                  a.getDataVenda(),
                  a.getHoraVenda().format(HH_MM),
                  a.rotuloForma(),
                  a.getValorBrutoCent());
        }
      }
      recusadas.add(
          new CieloRecebimentosResponse.Recusada(
              v.getId(),
              v.getDataVenda(),
              v.getHoraVenda().format(HH_MM),
              v.rotuloForma(),
              v.getBandeira(),
              v.getValorBrutoCent(),
              v.getMotivo(),
              v.getNsu(),
              refeita,
              por));
    }

    List<CieloAlerta> alertas = alertaRepository.findByEstabelecimentoOrderByIdAsc(estab);
    Set<Long> idsCancelamento =
        alertas.stream()
            .filter(a -> a.getTipo() == CieloAlertaTipo.CANCELAMENTO && a.getVendaId() != null)
            .map(CieloAlerta::getVendaId)
            .collect(Collectors.toSet());
    List<Cancelamento> cancelamentos =
        idsCancelamento.isEmpty()
            ? List.of()
            : vendaRepository.findByIdIn(idsCancelamento).stream()
                .sorted(
                    Comparator.comparing(CieloVenda::getDataVenda)
                        .thenComparing(CieloVenda::getHoraVenda))
                .map(
                    v ->
                        new Cancelamento(
                            v.getDataVenda(),
                            v.getHoraVenda().format(HH_MM),
                            v.rotuloForma(),
                            v.getValorBrutoCent(),
                            v.getStatus(),
                            v.getMotivo(),
                            v.getDataLancamento()))
                .toList();
    List<String> outros =
        alertas.stream()
            .filter(a -> a.getTipo() != CieloAlertaTipo.CANCELAMENTO)
            .map(CieloAlerta::getTexto)
            .toList();
    Atencao atencao =
        new Atencao(recusadas.stream().filter(r -> !r.refeita()).toList(), cancelamentos, outros);

    Carga cargaDto =
        new Carga(
            estab,
            carga.getHistoricoInicio(),
            carga.getHistoricoFim(),
            carga.getHojeData(),
            carga.getHojeAteHora() == null ? null : carga.getHojeAteHora().format(HH_MM),
            carga.getAtualizadoEm().atZone(CieloRelogio.FUSO).toOffsetDateTime().toString(),
            CieloJson.lerListaDeMapas(carga.getAvisos()).stream()
                .map(m -> new CieloRecebimentosResponse.Aviso(m.get("codigo"), m.get("mensagem")))
                .toList());

    return new CieloRecebimentosResponse(
        cargaDto, hoje, resumo, datas, jaCaiuDto, atencao, recusadas);
  }

  private static long soma(List<Linha> ls, java.util.function.ToLongFunction<Linha> f) {
    return ls.stream().mapToLong(f).sum();
  }
}
