package com.hortifruti.sl.hortifruti.service.cielo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.hortifruti.sl.hortifruti.dto.cielo.CieloRecebimentosResponse;
import com.hortifruti.sl.hortifruti.model.cielo.CieloCarga;
import com.hortifruti.sl.hortifruti.model.cielo.CieloFormaCategoria;
import com.hortifruti.sl.hortifruti.model.cielo.CieloRecebimento;
import com.hortifruti.sl.hortifruti.model.cielo.CieloRecebimentoDiaVenda;
import com.hortifruti.sl.hortifruti.repository.cielo.CieloAlertaRepository;
import com.hortifruti.sl.hortifruti.repository.cielo.CieloCargaRepository;
import com.hortifruti.sl.hortifruti.repository.cielo.CieloRecebimentoDiaVendaRepository;
import com.hortifruti.sl.hortifruti.repository.cielo.CieloRecebimentoRepository;
import com.hortifruti.sl.hortifruti.repository.cielo.CieloRecusadaRepository;
import com.hortifruti.sl.hortifruti.repository.cielo.CieloVendaRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** "Hoje/amanhã/já caiu" são calculados na consulta com a data atual (D8, B21, B25). */
class CieloConsultaServiceTest {

  private final CieloCargaRepository cargaRepo = mock(CieloCargaRepository.class);
  private final CieloRecebimentoRepository recebimentoRepo = mock(CieloRecebimentoRepository.class);
  private final CieloRecebimentoDiaVendaRepository diaRepo =
      mock(CieloRecebimentoDiaVendaRepository.class);
  private final CieloVendaRepository vendaRepo = mock(CieloVendaRepository.class);
  private final CieloRecusadaRepository recusadaRepo = mock(CieloRecusadaRepository.class);
  private final CieloAlertaRepository alertaRepo = mock(CieloAlertaRepository.class);

  @BeforeEach
  void preparar() {
    CieloCarga carga =
        CieloCarga.builder()
            .estabelecimento("1091606460")
            .historicoInicio(LocalDate.of(2026, 12, 6))
            .historicoFim(LocalDate.of(2026, 12, 12))
            .atualizadoEm(LocalDateTime.of(2026, 12, 13, 16, 53))
            .build();
    when(cargaRepo.findAll()).thenReturn(List.of(carga));
    when(recebimentoRepo.findByEstabelecimentoOrderByDataPagamentoAsc("1091606460"))
        .thenReturn(
            List.of(
                rec(1L, 11, CieloFormaCategoria.PIX, false, 10, 10000, -100, 9900),
                rec(2L, 14, CieloFormaCategoria.CREDITO_A_VISTA, false, 20, 50000, -1800, 48200),
                rec(3L, 14, CieloFormaCategoria.DEBITO_A_VISTA, true, 5, 3000, -51, 2949),
                rec(4L, 21, CieloFormaCategoria.CREDITO_A_VISTA, false, 8, 20000, -720, 19280)));
    when(diaRepo.findByRecebimentoIdIn(any()))
        .thenReturn(
            List.of(
                dia(1L, 11, 10), dia(2L, 6, 10), dia(2L, 7, 10), dia(3L, 13, 5), dia(4L, 11, 8)));
    when(vendaRepo.findByEstabelecimentoAndStatusCategoriaOrderByDataVendaAscHoraVendaAsc(
            any(), any()))
        .thenReturn(List.of());
    when(recusadaRepo.findByEstabelecimento(any())).thenReturn(List.of());
    when(alertaRepo.findByEstabelecimentoOrderByIdAsc(any())).thenReturn(List.of());
  }

  private static CieloRecebimento rec(
      long id,
      int diaPagamento,
      CieloFormaCategoria forma,
      boolean estimado,
      int qtd,
      long bruto,
      long taxa,
      long liquido) {
    return CieloRecebimento.builder()
        .id(id)
        .estabelecimento("1091606460")
        .dataPagamento(LocalDate.of(2026, 12, diaPagamento))
        .formaCategoria(forma)
        .formaRotulo(forma.rotulo(null))
        .estimado(estimado)
        .qtdVendas(qtd)
        .brutoCent(bruto)
        .taxaCent(taxa)
        .liquidoCent(liquido)
        .build();
  }

  private static CieloRecebimentoDiaVenda dia(long recId, int dia, int qtd) {
    return CieloRecebimentoDiaVenda.builder()
        .recebimentoId(recId)
        .dataVenda(LocalDate.of(2026, 12, dia))
        .qtd(qtd)
        .build();
  }

  private CieloRecebimentosResponse consultarEm(String dataIso) {
    Clock clock = Clock.fixed(Instant.parse(dataIso + "T15:00:00Z"), CieloRelogio.FUSO);
    return new CieloConsultaService(
            cargaRepo,
            recebimentoRepo,
            diaRepo,
            vendaRepo,
            recusadaRepo,
            alertaRepo,
            new CieloRelogio(clock))
        .consultar();
  }

  @Test
  void semDadosDevolveCargaNula() {
    when(cargaRepo.findAll()).thenReturn(List.of());
    CieloRecebimentosResponse r = consultarEm("2026-12-13");
    assertThat(r.carga()).isNull();
    assertThat(r.resumo()).isNull();
  }

  @Test
  void resumoSeparaJaCaiuAindaVaiCairEAmanha() {
    CieloRecebimentosResponse r = consultarEm("2026-12-13");

    assertThat(r.hoje()).isEqualTo(LocalDate.of(2026, 12, 13));
    var resumo = r.resumo();
    assertThat(resumo.vendidoBrutoCent()).isEqualTo(83000);
    assertThat(resumo.taxasCent()).isEqualTo(2671);
    assertThat(resumo.liquidoCent()).isEqualTo(80329);
    assertThat(resumo.liquidoEstimadoCent()).isEqualTo(2949);
    assertThat(resumo.qtdVendas()).isEqualTo(43);
    assertThat(resumo.jaCaiuCent()).isEqualTo(9900);
    assertThat(resumo.aindaVaiCairCent()).isEqualTo(70429);
    // invariante: já caiu + ainda vai cair = líquido; vendido − taxas = líquido
    assertThat(resumo.jaCaiuCent() + resumo.aindaVaiCairCent()).isEqualTo(resumo.liquidoCent());
    assertThat(resumo.vendidoBrutoCent() - resumo.taxasCent()).isEqualTo(resumo.liquidoCent());
    assertThat(resumo.amanha().data()).isEqualTo(LocalDate.of(2026, 12, 14));
    assertThat(resumo.amanha().liquidoCent()).isEqualTo(48200 + 2949);
    assertThat(resumo.proximoPagamento()).isNull();
    assertThat(resumo.percentualTaxa()).hasToString("3.22");
  }

  @Test
  void blocosPorDataSoTemDatasDeHojeEmDiante_ExatasAntesDasEstimadas() {
    CieloRecebimentosResponse r = consultarEm("2026-12-13");

    assertThat(r.datas()).extracting(d -> d.data().getDayOfMonth()).containsExactly(14, 21);
    assertThat(r.datas().get(0).rotulo()).isEqualTo("amanha");
    assertThat(r.datas().get(1).rotulo()).isNull();
    var linhas14 = r.datas().get(0).linhas();
    assertThat(linhas14).extracting(l -> l.estimado()).containsExactly(false, true);
    assertThat(linhas14.get(0).vendasTexto()).isEqualTo("20 vendas, de 06 e 07/12");
    assertThat(linhas14.get(1).vendasTexto()).isEqualTo("5 vendas, de hoje 13/12");
    assertThat(r.datas().get(0).liquidoCent()).isEqualTo(48200 + 2949);

    assertThat(r.jaCaiu().totalLiquidoCent()).isEqualTo(9900);
    assertThat(r.jaCaiu().linhas()).hasSize(1);
  }

  @Test
  void virarODiaMudaJaCaiuEAmanhaSemNovoEnvio() {
    // B25: em 14/12 o que cai em 14/12 passa a ser "hoje" (ainda vai cair) e amanhã é 15/12 (nada)
    CieloRecebimentosResponse r = consultarEm("2026-12-14");

    assertThat(r.resumo().jaCaiuCent()).isEqualTo(9900);
    assertThat(r.resumo().aindaVaiCairCent()).isEqualTo(70429);
    assertThat(r.datas().get(0).rotulo()).isEqualTo("hoje");
    assertThat(r.resumo().amanha().liquidoCent()).isZero();
    // B21: sem pagamento amanhã -> mostra o próximo
    assertThat(r.resumo().proximoPagamento().data()).isEqualTo(LocalDate.of(2026, 12, 21));
    assertThat(r.resumo().proximoPagamento().liquidoCent()).isEqualTo(19280);

    // dois dias depois, o de 14/12 também "já caiu"
    CieloRecebimentosResponse depois = consultarEm("2026-12-15");
    assertThat(depois.resumo().jaCaiuCent()).isEqualTo(9900 + 48200 + 2949);
    assertThat(depois.resumo().jaCaiuCent() + depois.resumo().aindaVaiCairCent())
        .isEqualTo(depois.resumo().liquidoCent());
  }
}
