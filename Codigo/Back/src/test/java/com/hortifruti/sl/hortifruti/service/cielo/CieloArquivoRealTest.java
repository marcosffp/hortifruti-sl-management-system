package com.hortifruti.sl.hortifruti.service.cielo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.hortifruti.sl.hortifruti.model.cielo.CieloFormaCategoria;
import com.hortifruti.sl.hortifruti.model.cielo.CieloStatusCategoria;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * Confere o arquivo REAL do histórico (06 a 12/12/2026) com os números da seção 14 da issue. O CSV
 * tem dados pessoais (nome, CPF/CNPJ, cartão mascarado), então NÃO é versionado: o teste só roda se
 * o arquivo existir. Caminho: variável {@code CIELO_CSV_HISTORICO} ou a raiz do repositório.
 */
class CieloArquivoRealTest {

  private static final LocalDate HOJE = LocalDate.of(2026, 12, 13);
  private static CieloArquivoLido lido;

  @BeforeAll
  static void carregar() throws IOException {
    String env = System.getenv("CIELO_CSV_HISTORICO");
    Path path =
        env != null
            ? Path.of(env)
            : Path.of("../../Vendas_cielo_historico_detalhe-20261206-20261212-1-1-csv.csv");
    assumeTrue(Files.exists(path), "CSV real do histórico não encontrado: teste ignorado");
    lido = new CieloArquivoParser().ler(path.getFileName().toString(), Files.readAllBytes(path));
  }

  @Test
  void totaisDoArquivoBatemComSecao14_1() {
    assertThat(lido.erros()).isEmpty();
    assertThat(lido.tipo()).isEqualTo(CieloArquivoTipo.HISTORICO);
    assertThat(lido.periodoInicio()).isEqualTo(LocalDate.of(2026, 12, 6));
    assertThat(lido.periodoFim()).isEqualTo(LocalDate.of(2026, 12, 12));
    assertThat(lido.linhas()).hasSize(325);

    var aprovadas =
        lido.linhas().stream()
            .map(CieloArquivoLido.Linha::venda)
            .filter(v -> v.getStatusCategoria() == CieloStatusCategoria.APROVADA)
            .toList();
    assertThat(aprovadas).hasSize(316);
    assertThat(aprovadas.stream().mapToLong(v -> v.getValorBrutoCent()).sum()).isEqualTo(1262373);
    assertThat(aprovadas.stream().mapToLong(v -> v.getTaxaCent()).sum()).isEqualTo(-36978);
    assertThat(aprovadas.stream().mapToLong(v -> v.getValorLiquidoCent()).sum()).isEqualTo(1225395);

    Map<CieloFormaCategoria, Long> qtd =
        aprovadas.stream()
            .collect(Collectors.groupingBy(v -> v.getFormaCategoria(), Collectors.counting()));
    assertThat(qtd)
        .containsEntry(CieloFormaCategoria.CREDITO_A_VISTA, 199L)
        .containsEntry(CieloFormaCategoria.PIX, 100L)
        .containsEntry(CieloFormaCategoria.VALE, 10L)
        .containsEntry(CieloFormaCategoria.DEBITO_A_VISTA, 5L)
        .containsEntry(CieloFormaCategoria.DEBITO_PRE_PAGO, 1L)
        .containsEntry(CieloFormaCategoria.CREDITO_PRE_PAGO, 1L);
  }

  @Test
  void jaCaiuBateComSecao14_5() {
    CieloResultadoCalculo r =
        new CieloProcessador(new CieloCalendario("")).processar(List.of(lido), HOJE);
    assertThat(r.erros()).isEmpty();

    var jaCaiu =
        r.recebimentos().stream()
            .filter(x -> x.recebimento().getDataPagamento().isBefore(HOJE))
            .toList();
    assertThat(jaCaiu.stream().mapToLong(x -> x.recebimento().getBrutoCent()).sum())
        .isEqualTo(329200);
    assertThat(jaCaiu.stream().mapToLong(x -> x.recebimento().getTaxaCent()).sum())
        .isEqualTo(-3101);
    assertThat(jaCaiu.stream().mapToLong(x -> x.recebimento().getLiquidoCent()).sum())
        .isEqualTo(326099);
    assertThat(jaCaiu).hasSize(9);

    // 14.4: crédito à vista que cai na seg 14/12 (134 vendas de 06 a 10/12)
    var credito14 =
        r.recebimentos().stream()
            .filter(x -> x.recebimento().getDataPagamento().equals(LocalDate.of(2026, 12, 14)))
            .filter(x -> x.recebimento().getFormaCategoria() == CieloFormaCategoria.CREDITO_A_VISTA)
            .findFirst()
            .orElseThrow();
    assertThat(credito14.recebimento().getQtdVendas()).isEqualTo(134);
    assertThat(credito14.recebimento().getBrutoCent()).isEqualTo(559361);
    assertThat(credito14.recebimento().getTaxaCent()).isEqualTo(-20519);
    assertThat(credito14.recebimento().getLiquidoCent()).isEqualTo(538842);
  }

  @Test
  void recusadasDoHistoricoBatemComSecao14_6() {
    CieloResultadoCalculo r =
        new CieloProcessador(new CieloCalendario("")).processar(List.of(lido), HOJE);
    assertThat(r.recusadas()).hasSize(9);
    var semNova = r.recusadas().stream().filter(x -> x.refeitaPor() == null).toList();
    assertThat(semNova).hasSize(2);
    assertThat(semNova.stream().mapToLong(x -> x.venda().getValorBrutoCent()).sorted().toArray())
        .containsExactly(500, 970);
  }
}
