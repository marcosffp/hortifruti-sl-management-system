package com.hortifruti.sl.hortifruti.service.cielo;

import static com.hortifruti.sl.hortifruti.service.cielo.CieloCsv.historico;
import static com.hortifruti.sl.hortifruti.service.cielo.CieloCsv.hoje;
import static com.hortifruti.sl.hortifruti.service.cielo.CieloCsv.linhaA;
import static com.hortifruti.sl.hortifruti.service.cielo.CieloCsv.recusadaA;
import static com.hortifruti.sl.hortifruti.service.cielo.CieloCsv.recusadaB;
import static com.hortifruti.sl.hortifruti.service.cielo.CieloCsv.vendaA;
import static com.hortifruti.sl.hortifruti.service.cielo.CieloCsv.vendaB;
import static org.assertj.core.api.Assertions.assertThat;

import com.hortifruti.sl.hortifruti.dto.cielo.CieloErro;
import com.hortifruti.sl.hortifruti.model.cielo.CieloAlertaTipo;
import com.hortifruti.sl.hortifruti.model.cielo.CieloFormaCategoria;
import com.hortifruti.sl.hortifruti.model.cielo.CieloStatusCategoria;
import com.hortifruti.sl.hortifruti.model.cielo.CieloVenda;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/** Regras da seção 7 e casos de borda da seção 12, com dados sintéticos pequenos. */
class CieloProcessadorTest {

  private static final LocalDate HOJE = LocalDate.of(2026, 12, 13);

  private final CieloArquivoParser parser = new CieloArquivoParser();
  private final CieloProcessador processador = new CieloProcessador(new CieloCalendario(""));

  private CieloArquivoLido ler(String nome, byte[] bytes) {
    CieloArquivoLido l = parser.ler(nome, bytes);
    assertThat(l.erros()).as("erros de leitura de " + nome).isEmpty();
    return l;
  }

  /** Histórico de 06 a 12/12: crédito (taxa 3,6%), débito (1,7%), vale (3,6%) e Pix (0,9%). */
  private CieloArquivoLido historicoBase() {
    return ler(
        "hist.csv",
        historico(
            "06/12/2026 à 12/12/2026",
            null,
            vendaA(
                "06/12/2026",
                "09:00",
                "Crédito à vista",
                "1.000,00",
                "-36,00",
                "964,00",
                "14/12/2026",
                "1"),
            vendaA(
                "11/12/2026",
                "09:00",
                "Crédito à vista",
                "500,00",
                "-18,00",
                "482,00",
                "21/12/2026",
                "2"),
            vendaA(
                "08/12/2026",
                "10:00",
                "Débito à vista",
                "100,00",
                "-1,70",
                "98,30",
                "09/12/2026",
                "3"),
            vendaA(
                "06/12/2026",
                "11:00",
                "Multibenefícios",
                "100,00",
                "-3,60",
                "96,40",
                "21/12/2026",
                "4"),
            vendaA(
                "07/12/2026",
                "12:00",
                "QR Code Dinâmico",
                "200,00",
                "-1,80",
                "198,20",
                "07/12/2026",
                "5")));
  }

  private CieloResultadoCalculo ok(CieloResultadoCalculo r) {
    assertThat(r.erros()).isEmpty();
    return r;
  }

  private static CieloVenda venda(CieloResultadoCalculo r, String nsu) {
    return r.vendas().stream().filter(v -> v.getNsu().equals(nsu)).findFirst().orElseThrow();
  }

  @Test
  void historicoUsaLiquidoETaxaDaCieloEAgrupaPorDataEForma() {
    CieloResultadoCalculo r = ok(processador.processar(List.of(historicoBase()), HOJE));

    assertThat(r.recebimentos()).hasSize(5);
    var credito14 =
        r.recebimentos().stream()
            .filter(x -> x.recebimento().getDataPagamento().equals(LocalDate.of(2026, 12, 14)))
            .findFirst()
            .orElseThrow();
    assertThat(credito14.recebimento().getBrutoCent()).isEqualTo(100000);
    assertThat(credito14.recebimento().getTaxaCent()).isEqualTo(-3600);
    assertThat(credito14.recebimento().getLiquidoCent()).isEqualTo(96400);
    assertThat(credito14.recebimento().isEstimado()).isFalse();
    assertThat(r.hojeData()).isNull();
    assertThat(r.avisos().stream().filter(a -> !a.codigo().equals("INFO"))).isEmpty();
  }

  @Test
  void vendasDeHojeSaoEstimadasComTaxaMediaEDataPorForma() {
    // B3: histórico 06..12 + hoje 13/12 -> sem aviso de lacuna
    CieloArquivoLido hoje =
        ler(
            "hoje.csv",
            hoje(
                "13/12/2026 à 13/12/2026",
                null,
                null,
                vendaB("13/12/2026", "10:00", "Débito à vista", "50,00", "10"),
                vendaB("13/12/2026", "10:05", "Crédito à vista", "200,00", "11"),
                vendaB("13/12/2026", "10:10", "Multibenefícios", "100,00", "12"),
                vendaB("13/12/2026", "10:15", "QR Code Dinâmico", "10,00", "13")));
    CieloResultadoCalculo r = ok(processador.processar(List.of(historicoBase(), hoje), HOJE));

    assertThat(r.avisos().stream().map(CieloAviso::codigo)).doesNotContain("A02", "A04");

    CieloVenda debito = venda(r, "10");
    assertThat(debito.isEstimado()).isTrue();
    assertThat(debito.getTaxaCent()).isEqualTo(-85); // 1,70% de 50,00
    assertThat(debito.getValorLiquidoCent()).isEqualTo(4915);
    assertThat(debito.getDataPrevistaPagamento()).isEqualTo(LocalDate.of(2026, 12, 14));

    CieloVenda credito = venda(r, "11");
    // taxa média do crédito = (36,00+18,00)/(1000+500) = 3,6% -> 7,20
    assertThat(credito.getTaxaCent()).isEqualTo(-720);
    assertThat(credito.getDataPrevistaPagamento()).isEqualTo(LocalDate.of(2026, 12, 21));

    assertThat(venda(r, "12").getDataPrevistaPagamento()).isEqualTo(LocalDate.of(2026, 12, 28));
    assertThat(venda(r, "13").getDataPrevistaPagamento()).isEqualTo(HOJE);
    assertThat(r.hojeData()).isEqualTo(HOJE);

    // estimadas ficam em linhas SEPARADAS das exatas, mesmo na mesma data/forma
    long linhasDe14 =
        r.recebimentos().stream()
            .filter(x -> x.recebimento().getDataPagamento().equals(LocalDate.of(2026, 12, 14)))
            .count();
    assertThat(linhasDe14).isEqualTo(2); // crédito exato (histórico) + débito estimado
  }

  @Test
  void arredondaPorVendaMeiaParaCima() {
    // Pix 0,9%: 10,50 × 0,9% = 9,45 centavos -> 9 ; 10,60 → 9,54 -> 10
    CieloArquivoLido hoje =
        ler(
            "hoje.csv",
            hoje(
                "13/12/2026 à 13/12/2026",
                null,
                null,
                vendaB("13/12/2026", "10:00", "QR Code Dinâmico", "10,50", "20"),
                vendaB("13/12/2026", "10:01", "QR Code Dinâmico", "10,60", "21")));
    CieloResultadoCalculo r = ok(processador.processar(List.of(historicoBase(), hoje), HOJE));
    assertThat(venda(r, "20").getTaxaCent()).isEqualTo(-9);
    assertThat(venda(r, "21").getTaxaCent()).isEqualTo(-10);
  }

  @Test
  void formaSemHistoricoFicaSemEstimativaEComAviso() {
    // B18: não existe débito pré-pago no histórico
    CieloArquivoLido hoje =
        ler(
            "hoje.csv",
            hoje(
                "13/12/2026 à 13/12/2026",
                null,
                null,
                vendaB("13/12/2026", "10:00", "Débito pré-pago", "20,00", "30")));
    CieloResultadoCalculo r = ok(processador.processar(List.of(historicoBase(), hoje), HOJE));

    CieloVenda v = venda(r, "30");
    assertThat(v.getValorLiquidoCent()).isNull();
    assertThat(v.getDataPrevistaPagamento()).isNull();
    assertThat(v.getTaxaCent()).isZero();
    assertThat(r.avisos())
        .anyMatch(a -> a.codigo().equals("A04") && a.mensagem().contains("Débito pré-pago"));
    assertThat(r.alertas()).anyMatch(a -> a.tipo() == CieloAlertaTipo.VENDA_SEM_ESTIMATIVA);
    // não entra em nenhuma data
    assertThat(r.recebimentos().stream().mapToLong(x -> x.recebimento().getQtdVendas()).sum())
        .isEqualTo(5);
  }

  @Test
  void lacunaEntreHistoricoEHojeGeraA02() {
    // B4: histórico até 10/12 + hoje 13/12
    CieloArquivoLido hist =
        ler(
            "h.csv",
            historico(
                "06/12/2026 à 10/12/2026",
                null,
                vendaA(
                    "06/12/2026",
                    "09:00",
                    "Débito à vista",
                    "100,00",
                    "-1,70",
                    "98,30",
                    "07/12/2026",
                    "1")));
    CieloArquivoLido hoje =
        ler(
            "hoje.csv",
            hoje(
                "13/12/2026 à 13/12/2026",
                null,
                null,
                vendaB("13/12/2026", "10:00", "Débito à vista", "50,00", "2")));
    CieloResultadoCalculo r = ok(processador.processar(List.of(hist, hoje), HOJE));
    assertThat(r.avisos())
        .anyMatch(
            a -> a.codigo().equals("A02") && a.mensagem().equals("Faltam dados de 11/12 a 12/12."));
  }

  @Test
  void historicoPrevaleceSobreHojeNoMesmoDia() {
    // B5: histórico cobre 13/12; as linhas do relatório de hoje são descartadas
    CieloArquivoLido hist =
        ler(
            "h.csv",
            historico(
                "06/12/2026 à 13/12/2026",
                null,
                vendaA(
                    "13/12/2026",
                    "09:00",
                    "Débito à vista",
                    "100,00",
                    "-1,70",
                    "98,30",
                    "14/12/2026",
                    "1")));
    CieloArquivoLido hoje =
        ler(
            "hoje.csv",
            hoje(
                "13/12/2026 à 13/12/2026",
                "01.00.00 – 15.00.59",
                null,
                vendaB("13/12/2026", "09:00", "Débito à vista", "100,00", "9"),
                vendaB("13/12/2026", "10:00", "Débito à vista", "55,00", "10")));
    CieloResultadoCalculo r = ok(processador.processar(List.of(hist, hoje), HOJE));

    assertThat(r.vendas()).hasSize(1);
    assertThat(r.vendas().get(0).isEstimado()).isFalse();
    assertThat(r.hojeData()).isNull();
    assertThat(r.avisos().stream().map(CieloAviso::codigo)).doesNotContain("A01");
  }

  @Test
  void filtroDeHoraAntesDoFimDoDiaGeraA01() {
    CieloArquivoLido hoje =
        ler(
            "hoje.csv",
            hoje(
                "13/12/2026 à 13/12/2026",
                "01.00.00 – 15.00.59",
                null,
                vendaB("13/12/2026", "10:00", "Débito à vista", "50,00", "10")));
    CieloResultadoCalculo r = ok(processador.processar(List.of(historicoBase(), hoje), HOJE));
    assertThat(r.avisos())
        .anyMatch(
            a ->
                a.codigo().equals("A01")
                    && a.mensagem().startsWith("O relatório de hoje cobre só até 15:00."));
    assertThat(r.hojeAteHora()).isNotNull();
  }

  @Test
  void relatorioDeHojeDeOutroDiaGeraA03() {
    CieloArquivoLido hoje =
        ler(
            "hoje.csv",
            hoje(
                "14/12/2026 à 14/12/2026",
                null,
                null,
                vendaB("14/12/2026", "10:00", "Débito à vista", "50,00", "10")));
    CieloResultadoCalculo r = ok(processador.processar(List.of(historicoBase(), hoje), HOJE));
    assertThat(r.avisos())
        .anyMatch(a -> a.codigo().equals("A03") && a.mensagem().contains("14/12"));
  }

  @Test
  void recusadaRefeitaPorVendaDeMesmoValorLogoDepoisEmQualquerForma() {
    CieloArquivoLido hist =
        ler(
            "h.csv",
            historico(
                "11/12/2026 à 11/12/2026",
                null,
                recusadaA("11/12/2026", "16:54", "Crédito à vista", "140,97", "1"),
                recusadaA("11/12/2026", "16:55", "Crédito à vista", "140,97", "2"),
                vendaA(
                    "11/12/2026",
                    "16:55",
                    "QR Code Dinâmico",
                    "140,97",
                    "-1,27",
                    "139,70",
                    "11/12/2026",
                    "530273"),
                recusadaA("11/12/2026", "19:00", "Crédito à vista", "5,00", "3"),
                // mesmo valor mas ANTES da recusada: não conta
                vendaA(
                    "11/12/2026",
                    "18:00",
                    "Crédito à vista",
                    "5,00",
                    "-0,25",
                    "4,75",
                    "21/12/2026",
                    "4")));
    CieloResultadoCalculo r = ok(processador.processar(List.of(hist), HOJE));

    assertThat(r.recusadas()).hasSize(3);
    // B23: a mesma venda aprovada refaz as duas recusadas
    assertThat(r.recusadas().get(0).refeitaPor()).isNotNull();
    assertThat(r.recusadas().get(1).refeitaPor()).isSameAs(r.recusadas().get(0).refeitaPor());
    // B24
    assertThat(r.recusadas().get(2).venda().getNsu()).isEqualTo("3");
    assertThat(r.recusadas().get(2).refeitaPor()).isNull();
  }

  @Test
  void recusadaRefeitaNoDiaSeguinteMasNaoDoisDiasDepois() {
    CieloArquivoLido hist =
        ler(
            "h.csv",
            historico(
                "06/12/2026 à 12/12/2026",
                null,
                recusadaA("06/12/2026", "23:50", "Crédito à vista", "10,00", "1"),
                vendaA(
                    "07/12/2026",
                    "08:00",
                    "Crédito à vista",
                    "10,00",
                    "-0,36",
                    "9,64",
                    "14/12/2026",
                    "2"),
                recusadaA("08/12/2026", "10:00", "Crédito à vista", "20,00", "3"),
                vendaA(
                    "10/12/2026",
                    "08:00",
                    "Crédito à vista",
                    "20,00",
                    "-0,72",
                    "19,28",
                    "14/12/2026",
                    "4")));
    CieloResultadoCalculo r = ok(processador.processar(List.of(hist), HOJE));
    assertThat(r.recusadas().get(0).refeitaPor()).isNotNull();
    assertThat(r.recusadas().get(1).refeitaPor()).isNull();
  }

  @Test
  void recusadasNaoEntramNosValores() {
    CieloArquivoLido hist =
        ler(
            "h.csv",
            historico(
                "06/12/2026 à 06/12/2026",
                null,
                recusadaA("06/12/2026", "09:00", "Crédito à vista", "999,00", "1"),
                vendaA(
                    "06/12/2026",
                    "09:05",
                    "Crédito à vista",
                    "10,00",
                    "-0,36",
                    "9,64",
                    "14/12/2026",
                    "2")));
    CieloResultadoCalculo r = ok(processador.processar(List.of(hist), HOJE));
    assertThat(r.recebimentos()).hasSize(1);
    assertThat(r.recebimentos().get(0).recebimento().getBrutoCent()).isEqualTo(1000);
  }

  @Test
  void cancelamentoNaoSomaEGeraAlerta() {
    // B15
    String cancelada =
        linhaA(
            "Data da venda",
            "06/12/2026",
            "Hora da venda",
            "09:00",
            "Estabelecimento",
            "1091606460",
            "Forma de pagamento",
            "Crédito à vista",
            "Valor bruto",
            "50,00",
            "Valor Taxa/Tarifa",
            "0,00",
            "Valor líquido",
            "0,00",
            "Status da venda",
            "Cancelada total",
            "Data prevista do pagamento",
            "01/01/1001",
            "NSU/DOC",
            "9");
    CieloArquivoLido hist = ler("h.csv", historico("06/12/2026 à 06/12/2026", null, cancelada));
    CieloResultadoCalculo r = ok(processador.processar(List.of(hist), HOJE));

    assertThat(r.recebimentos()).isEmpty();
    assertThat(r.alertas()).hasSize(1);
    assertThat(r.alertas().get(0).tipo()).isEqualTo(CieloAlertaTipo.CANCELAMENTO);
    assertThat(r.alertas().get(0).texto())
        .isEqualTo(
            "Venda Cancelada total em 06/12 às 09:00, R$ 50,00. Confira no portal da Cielo.");
    assertThat(r.vendas().get(0).getStatusCategoria()).isEqualTo(CieloStatusCategoria.CANCELADA);
  }

  @Test
  void vendaParceladaNaoSomaEGeraAlerta() {
    // B16
    String parcelada =
        linhaA(
            "Data da venda",
            "06/12/2026",
            "Hora da venda",
            "09:00",
            "Estabelecimento",
            "1091606460",
            "Forma de pagamento",
            "Crédito parcelado",
            "Valor bruto",
            "100,00",
            "Valor Taxa/Tarifa",
            "-4,00",
            "Valor líquido",
            "96,00",
            "Status da venda",
            "Aprovada",
            "Data prevista do pagamento",
            "14/12/2026",
            "NSU/DOC",
            "9");
    CieloResultadoCalculo r =
        ok(
            processador.processar(
                List.of(ler("h.csv", historico("06/12/2026 à 06/12/2026", null, parcelada))),
                HOJE));
    assertThat(r.recebimentos()).isEmpty();
    assertThat(r.alertas().get(0).tipo()).isEqualTo(CieloAlertaTipo.VENDA_PARCELADA);
    assertThat(r.alertas().get(0).texto()).contains("Vendas parceladas ainda não são calculadas.");
  }

  @Test
  void formaNovaSomaComValoresDaCieloEGeraAviso() {
    // B17
    String nova =
        vendaA("06/12/2026", "09:00", "Voucher X", "30,00", "-1,00", "29,00", "10/12/2026", "9");
    CieloResultadoCalculo r =
        ok(
            processador.processar(
                List.of(ler("h.csv", historico("06/12/2026 à 06/12/2026", null, nova))), HOJE));
    assertThat(r.recebimentos()).hasSize(1);
    assertThat(r.recebimentos().get(0).recebimento().getFormaRotulo()).isEqualTo("Voucher X");
    assertThat(r.recebimentos().get(0).recebimento().getFormaCategoria())
        .isEqualTo(CieloFormaCategoria.OUTRA);
    assertThat(r.alertas()).anyMatch(a -> a.tipo() == CieloAlertaTipo.FORMA_DESCONHECIDA);
  }

  @Test
  void liquidoDivergenteDeBrutoMenosTaxaGeraAlertaMasUsaOLiquidoDaCielo() {
    String v =
        vendaA(
            "06/12/2026",
            "09:00",
            "Crédito à vista",
            "100,00",
            "-3,00",
            "90,00",
            "14/12/2026",
            "9");
    CieloResultadoCalculo r =
        ok(
            processador.processar(
                List.of(ler("h.csv", historico("06/12/2026 à 06/12/2026", null, v))), HOJE));
    assertThat(r.recebimentos().get(0).recebimento().getLiquidoCent()).isEqualTo(9000);
    assertThat(r.alertas()).anyMatch(a -> a.tipo() == CieloAlertaTipo.DIVERGENCIA_LIQUIDO);
  }

  @Test
  void mesmaVendaEmDoisArquivosIguaisManteUma() {
    // B1: reenviar o mesmo arquivo
    CieloResultadoCalculo r =
        ok(processador.processar(List.of(historicoBase(), historicoBase()), HOJE));
    assertThat(r.vendas()).hasSize(5);
  }

  @Test
  void mesmaVendaComValoresDiferentesGeraE07() {
    CieloArquivoLido a =
        ler(
            "a.csv",
            historico(
                "06/12/2026 à 06/12/2026",
                null,
                vendaA(
                    "06/12/2026",
                    "09:00",
                    "Crédito à vista",
                    "10,00",
                    "-0,36",
                    "9,64",
                    "14/12/2026",
                    "1")));
    CieloArquivoLido b =
        ler(
            "b.csv",
            historico(
                "06/12/2026 à 06/12/2026",
                null,
                vendaA(
                    "06/12/2026",
                    "09:00",
                    "Crédito à vista",
                    "11,00",
                    "-0,36",
                    "10,64",
                    "14/12/2026",
                    "1")));
    CieloResultadoCalculo r = processador.processar(List.of(a, b), HOJE);
    assertThat(r.erros()).extracting(CieloErro::codigo).containsExactly("E07");
  }

  @Test
  void estabelecimentosDiferentesGeramE08() {
    String outro =
        linhaA(
            "Data da venda",
            "06/12/2026",
            "Hora da venda",
            "09:00",
            "Estabelecimento",
            "9999999999",
            "Forma de pagamento",
            "Crédito à vista",
            "Valor bruto",
            "10,00",
            "Valor Taxa/Tarifa",
            "-0,36",
            "Valor líquido",
            "9,64",
            "Status da venda",
            "Aprovada",
            "Data prevista do pagamento",
            "14/12/2026",
            "NSU/DOC",
            "7");
    CieloArquivoLido a = ler("a.csv", historico("06/12/2026 à 06/12/2026", null, outro));
    CieloResultadoCalculo r = processador.processar(List.of(historicoBase(), a), HOJE);
    assertThat(r.erros()).extracting(CieloErro::codigo).containsExactly("E08");
  }

  @Test
  void diaSemVendaNoMeioDoPeriodoNaoGeraErroNemLacuna() {
    // B19: o período vem do cabeçalho, não da menor/maior data das linhas
    CieloResultadoCalculo r = ok(processador.processar(List.of(historicoBase()), HOJE));
    assertThat(r.historicoInicio()).isEqualTo(LocalDate.of(2026, 12, 6));
    assertThat(r.historicoFim()).isEqualTo(LocalDate.of(2026, 12, 12));
    assertThat(r.avisos().stream().map(CieloAviso::codigo)).doesNotContain("A02");
  }

  @Test
  void parcelaMaiorQueUmEmRelatorioDeHojeEParcelada() {
    String parcelada =
        CieloCsv.linhaB(
            "Data da venda",
            "13/12/2026",
            "Hora da venda",
            "10:00",
            "Estabelecimento",
            "1091606460",
            "Forma de pagamento",
            "Crédito à vista",
            "Quantidade total de parcelas",
            "3",
            "Valor bruto",
            "90,00",
            "Status da venda",
            "Aprovada",
            "NSU/DOC",
            "77");
    CieloArquivoLido hoje = ler("hoje.csv", hoje("13/12/2026 à 13/12/2026", null, null, parcelada));
    CieloResultadoCalculo r = ok(processador.processar(List.of(historicoBase(), hoje), HOJE));
    assertThat(venda(r, "77").getStatusCategoria()).isEqualTo(CieloStatusCategoria.OUTRO);
    assertThat(r.alertas()).anyMatch(a -> a.tipo() == CieloAlertaTipo.VENDA_PARCELADA);
  }

  @Test
  void recusadasDeHojeTambemSaoAvaliadas() {
    CieloArquivoLido hoje =
        ler(
            "hoje.csv",
            hoje(
                "13/12/2026 à 13/12/2026",
                null,
                null,
                recusadaB("13/12/2026", "09:15", "Débito à vista", "24,20", "1"),
                vendaB("13/12/2026", "09:16", "Débito à vista", "24,20", "2")));
    CieloResultadoCalculo r = ok(processador.processar(List.of(historicoBase(), hoje), HOJE));
    Optional<CieloResultadoCalculo.Recusada> rec = r.recusadas().stream().findFirst();
    assertThat(rec).isPresent();
    assertThat(rec.get().refeitaPor().getNsu()).isEqualTo("2");
  }
}
