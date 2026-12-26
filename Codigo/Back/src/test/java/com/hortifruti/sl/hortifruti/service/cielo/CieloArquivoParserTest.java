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
import com.hortifruti.sl.hortifruti.model.cielo.CieloFormaCategoria;
import com.hortifruti.sl.hortifruti.model.cielo.CieloOrigem;
import com.hortifruti.sl.hortifruti.model.cielo.CieloStatusCategoria;
import com.hortifruti.sl.hortifruti.model.cielo.CieloVenda;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import org.junit.jupiter.api.Test;

class CieloArquivoParserTest {

  private final CieloArquivoParser parser = new CieloArquivoParser();

  private static List<String> codigos(CieloArquivoLido l) {
    return l.erros().stream().map(CieloErro::codigo).toList();
  }

  private byte[] historicoSimples() {
    return historico(
        "06/12/2026 à 12/12/2026",
        "3;1121,40;-39,09;1040,14",
        vendaA(
            "06/12/2026",
            "09:01",
            "Crédito à vista",
            "28,19",
            "-1,02",
            "27,17",
            "14/12/2026",
            "69432"),
        vendaA(
            "07/12/2026",
            "10:00",
            "Crédito à vista",
            "1.051,04",
            "-38,07",
            "1.012,97",
            "14/12/2026",
            "70000"),
        recusadaA("08/12/2026", "18:20", "Crédito à vista", "42,17", "69670"));
  }

  @Test
  void leHistoricoEmWindows1252ComCabecalhoDuplicado() {
    CieloArquivoLido r = parser.ler("hist.csv", historicoSimples());

    assertThat(r.erros()).isEmpty();
    assertThat(r.tipo()).isEqualTo(CieloArquivoTipo.HISTORICO);
    assertThat(r.periodoInicio()).isEqualTo(LocalDate.of(2026, 12, 6));
    assertThat(r.periodoFim()).isEqualTo(LocalDate.of(2026, 12, 12));
    assertThat(r.estabelecimentoCabecalho()).isEqualTo("1091606460");
    assertThat(r.temTotalizador()).isTrue();
    assertThat(r.linhas()).hasSize(3);

    CieloVenda v = r.linhas().get(0).venda();
    assertThat(v.getFormaPagamento()).isEqualTo("Crédito à vista"); // acentos sem "�"
    assertThat(v.getFormaCategoria()).isEqualTo(CieloFormaCategoria.CREDITO_A_VISTA);
    assertThat(v.getValorBrutoCent()).isEqualTo(2819);
    assertThat(v.getTaxaCent()).isEqualTo(-102);
    assertThat(v.getValorLiquidoCent()).isEqualTo(2717);
    assertThat(v.getDataPrevistaPagamento()).isEqualTo(LocalDate.of(2026, 12, 14));
    assertThat(v.getHoraVenda()).isEqualTo(LocalTime.of(9, 1));
    assertThat(v.getOrigem()).isEqualTo(CieloOrigem.HISTORICO);
    assertThat(v.isEstimado()).isFalse();
    assertThat(r.linhas().get(1).venda().getValorBrutoCent()).isEqualTo(105104);
  }

  @Test
  void dataSentinelaDeNaoAprovadaViraNula() {
    CieloVenda recusada = parser.ler("h.csv", historicoSimples()).linhas().get(2).venda();
    assertThat(recusada.getStatusCategoria()).isEqualTo(CieloStatusCategoria.RECUSADA);
    assertThat(recusada.getDataPrevistaPagamento()).isNull();
    assertThat(recusada.getValorBrutoCent()).isEqualTo(4217);
  }

  @Test
  void aceitaUtf8TambemSemQuebrarAcentos() {
    byte[] utf8 =
        new String(historicoSimples(), java.nio.charset.Charset.forName("windows-1252"))
            .getBytes(StandardCharsets.UTF_8);
    CieloArquivoLido r = parser.ler("utf8.csv", utf8);
    assertThat(r.erros()).isEmpty();
    assertThat(r.linhas().get(0).venda().getFormaPagamento()).isEqualTo("Crédito à vista");
  }

  @Test
  void campoComAspasESoEspacosViraVazio() {
    String linha =
        linhaA(
            "Data da venda",
            "06/12/2026",
            "Hora da venda",
            "09:17",
            "Estabelecimento",
            "1091606460",
            "Forma de pagamento",
            "Crédito à vista",
            "Bandeira",
            "Elo",
            "Valor bruto",
            "33,89",
            "Valor Taxa/Tarifa",
            "-1,40",
            "Valor líquido",
            "32,49",
            "Status da venda",
            "Aprovada",
            "Data prevista do pagamento",
            "14/12/2026",
            "NSU/DOC",
            "69435",
            "Nota fiscal",
            "\"         \"",
            "Origem do valor",
            "\\N");
    CieloArquivoLido r =
        parser.ler("h.csv", historico("06/12/2026 à 06/12/2026", "1;33,89;-1,40;32,49", linha));
    assertThat(r.erros()).isEmpty();
    assertThat(r.linhas()).hasSize(1);
  }

  @Test
  void totalizadorDiferenteDasLinhasGeraE05() {
    byte[] arq =
        historico(
            "06/12/2026 à 06/12/2026",
            "1;99,99;-1,02;27,17",
            vendaA(
                "06/12/2026",
                "09:01",
                "Crédito à vista",
                "28,19",
                "-1,02",
                "27,17",
                "14/12/2026",
                "1"));
    assertThat(codigos(parser.ler("h.csv", arq))).containsExactly("E05");
  }

  @Test
  void totalizadorIncluiRecusadasNaQuantidadeEnoBruto() {
    byte[] arq =
        historico(
            "06/12/2026 à 06/12/2026",
            "2;70,36;-1,02;27,17",
            vendaA(
                "06/12/2026",
                "09:01",
                "Crédito à vista",
                "28,19",
                "-1,02",
                "27,17",
                "14/12/2026",
                "1"),
            recusadaA("06/12/2026", "09:05", "Crédito à vista", "42,17", "2"));
    assertThat(parser.ler("h.csv", arq).erros()).isEmpty();
  }

  @Test
  void semTotalizadorPulaAConferenciaSemBloquear() {
    byte[] arq =
        historico(
            "06/12/2026 à 06/12/2026",
            null,
            vendaA(
                "06/12/2026",
                "09:01",
                "Crédito à vista",
                "28,19",
                "-1,02",
                "27,17",
                "14/12/2026",
                "1"));
    CieloArquivoLido r = parser.ler("h.csv", arq);
    assertThat(r.erros()).isEmpty();
    assertThat(r.temTotalizador()).isFalse();
  }

  @Test
  void aprovadaComDataSentinelaGeraE09() {
    byte[] arq =
        historico(
            "06/12/2026 à 06/12/2026",
            null,
            vendaA(
                "06/12/2026",
                "09:01",
                "Crédito à vista",
                "28,19",
                "-1,02",
                "27,17",
                "01/01/1001",
                "1"));
    assertThat(codigos(parser.ler("h.csv", arq))).containsExactly("E09");
  }

  @Test
  void aprovadaComValorInvalidoGeraE04() {
    byte[] arq =
        historico(
            "06/12/2026 à 06/12/2026",
            null,
            vendaA(
                "06/12/2026",
                "09:01",
                "Crédito à vista",
                "abc",
                "-1,02",
                "27,17",
                "14/12/2026",
                "1"));
    assertThat(codigos(parser.ler("h.csv", arq))).containsExactly("E04");
  }

  @Test
  void linhaComColunasAMenosGeraE03() {
    byte[] arq =
        historico("06/12/2026 à 06/12/2026", null, "06/12/2026;09:01;1091606460;Crédito à vista");
    assertThat(codigos(parser.ler("h.csv", arq))).containsExactly("E03");
  }

  @Test
  void vendaRepetidaNoMesmoArquivoGeraE06() {
    String v =
        vendaA(
            "06/12/2026", "09:01", "Crédito à vista", "28,19", "-1,02", "27,17", "14/12/2026", "1");
    assertThat(codigos(parser.ler("h.csv", historico("06/12/2026 à 06/12/2026", null, v, v))))
        .containsExactly("E06");
  }

  @Test
  void mesmoNsuEmFormasDiferentesNaoEDuplicado() {
    // NSU de Pix usa outra série: a forma entra na chave.
    byte[] arq =
        historico(
            "06/12/2026 à 06/12/2026",
            null,
            vendaA(
                "06/12/2026",
                "09:01",
                "Crédito à vista",
                "28,19",
                "-1,02",
                "27,17",
                "14/12/2026",
                "530273"),
            vendaA(
                "06/12/2026",
                "09:02",
                "QR Code Dinâmico",
                "10,00",
                "-0,09",
                "9,91",
                "06/12/2026",
                "530273"));
    assertThat(parser.ler("h.csv", arq).erros()).isEmpty();
  }

  @Test
  void resumoPorDiaEhRejeitado() {
    String resumo =
        "Consolidado de vendas Cielo\r\nTotalizador\r\nFormas de pagamento;Quantidade de vendas;Valor bruto;Taxa/tarifa;Valor líquido\r\n"
            + "8;325;13020,85;-369,78;12253,95\r\n"
            + "Data da venda;Forma de pagamento;Quantidade de vendas;Valor bruto;Valor Taxa/Tarifa;Valor líquido\r\n"
            + "06/12/2026;Crédito à vista;14;465,41;-17,85;447,56\r\n";
    CieloArquivoLido r = parser.ler("resumo.csv", resumo.getBytes(StandardCharsets.UTF_8));
    assertThat(codigos(r)).containsExactly("E02");
    assertThat(r.erros().get(0).mensagem()).contains("resumo por dia");
  }

  @Test
  void arquivoSemTabelaGeraE01() {
    CieloArquivoLido r = parser.ler("x.csv", "nada aqui\r\n".getBytes(StandardCharsets.UTF_8));
    assertThat(codigos(r)).containsExactly("E01");
  }

  @Test
  void leRelatorioDeHojeSemTaxaNemData() {
    byte[] arq =
        hoje(
            "13/12/2026 à 13/12/2026",
            "01.00.00 – 15.00.59",
            "2;58,88",
            vendaB("13/12/2026", "12:38", "Débito à vista", "34,68", "100"),
            recusadaB("13/12/2026", "09:15", "Débito à vista", "24,20", "101"));
    CieloArquivoLido r = parser.ler("hoje.csv", arq);

    assertThat(r.erros()).isEmpty();
    assertThat(r.tipo()).isEqualTo(CieloArquivoTipo.HOJE);
    assertThat(r.horaFimFiltro()).isEqualTo(LocalTime.of(15, 0, 59));
    CieloVenda aprovada = r.linhas().get(0).venda();
    assertThat(aprovada.getOrigem()).isEqualTo(CieloOrigem.HOJE);
    assertThat(aprovada.isEstimado()).isTrue();
    assertThat(aprovada.getValorLiquidoCent()).isNull();
    assertThat(aprovada.getDataPrevistaPagamento()).isNull();
    CieloVenda recusada = r.linhas().get(1).venda();
    assertThat(recusada.getStatusCategoria()).isEqualTo(CieloStatusCategoria.RECUSADA);
    assertThat(recusada.getMotivo()).isEqualTo("Não autorizada");
  }

  @Test
  void statusDesconhecidoNuncaDerrubaOEnvio() {
    String linha =
        linhaA(
            "Data da venda",
            "06/12/2026",
            "Hora da venda",
            "09:01",
            "Estabelecimento",
            "1091606460",
            "Forma de pagamento",
            "Crédito à vista",
            "Valor bruto",
            "10,00",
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
    CieloArquivoLido r = parser.ler("h.csv", historico("06/12/2026 à 06/12/2026", null, linha));
    assertThat(r.erros()).isEmpty();
    assertThat(r.linhas().get(0).venda().getStatusCategoria())
        .isEqualTo(CieloStatusCategoria.CANCELADA);
  }

  @Test
  void vendaParceladaEMarcada() {
    String linha =
        linhaA(
            "Data da venda",
            "06/12/2026",
            "Hora da venda",
            "09:01",
            "Estabelecimento",
            "1091606460",
            "Forma de pagamento",
            "Crédito parcelado loja",
            "Valor bruto",
            "100,00",
            "Valor Taxa/Tarifa",
            "-3,00",
            "Valor líquido",
            "97,00",
            "Status da venda",
            "Aprovada",
            "Data prevista do pagamento",
            "14/12/2026",
            "NSU/DOC",
            "9");
    CieloArquivoLido r = parser.ler("h.csv", historico("06/12/2026 à 06/12/2026", null, linha));
    assertThat(r.linhas().get(0).parcelada()).isTrue();
    assertThat(r.linhas().get(0).venda().getStatusCategoria())
        .isEqualTo(CieloStatusCategoria.OUTRO);
  }
}
