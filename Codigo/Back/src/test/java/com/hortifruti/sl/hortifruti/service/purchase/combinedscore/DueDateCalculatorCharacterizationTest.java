package com.hortifruti.sl.hortifruti.service.purchase.combinedscore;

import static org.assertj.core.api.Assertions.assertThat;

import com.hortifruti.sl.hortifruti.model.purchase.Client;
import com.hortifruti.sl.hortifruti.service.purchase.client.ClientBusinessRules;
import java.time.LocalDate;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * TESTE DE CARACTERIZAÇÃO (Etapa 0). Registra o comportamento ATUAL de {@link DueDateCalculator} e
 * de {@link ClientBusinessRules}; não afirma que o comportamento é o desejado.
 *
 * <p>Calendário de 2026 usado nos exemplos (conferido à mão): 02/03 é segunda-feira; 21/03 é
 * sábado; 22/03 é domingo; 03/04 é Sexta-feira Santa; 21/04 (terça) é Tiradentes; 01/05 é Dia do
 * Trabalho.
 */
class DueDateCalculatorCharacterizationTest {

  private static Client cliente(String nome, String documento) {
    return Client.builder().clientName(nome).document(documento).build();
  }

  private static final String CNPJ = "12.345.678/0001-90";
  private static final String CPF = "123.456.789-09";

  // ---------------------------------------------------------------------------------------------
  // Guardas
  // ---------------------------------------------------------------------------------------------

  @Test
  void clienteNuloDevolveAPropriaDataDeConfirmacao() {
    LocalDate confirmacao = LocalDate.of(2026, 3, 2);
    assertThat(DueDateCalculator.calculate(null, confirmacao)).isEqualTo(confirmacao);
  }

  @Test
  void confirmacaoNulaDevolveNulo() {
    assertThat(DueDateCalculator.calculate(cliente("ACME", CNPJ), null)).isNull();
  }

  // ---------------------------------------------------------------------------------------------
  // CPF: 15 dias corridos, ajuste PREVIOUS_FRIDAY
  // ---------------------------------------------------------------------------------------------

  @Test
  @DisplayName("CPF: +15 dias corridos quando cai em dia útil")
  void cpfDiaUtilNaoAjusta() {
    assertThat(DueDateCalculator.calculate(cliente("Maria", CPF), LocalDate.of(2026, 3, 2)))
        .isEqualTo(LocalDate.of(2026, 3, 17));
  }

  @Test
  @DisplayName("CPF: sábado e domingo recuam para a sexta anterior")
  void cpfFimDeSemanaRecuaParaSexta() {
    // 06/03 + 15 = sábado 21/03 ; 07/03 + 15 = domingo 22/03
    assertThat(DueDateCalculator.calculate(cliente("Maria", CPF), LocalDate.of(2026, 3, 6)))
        .isEqualTo(LocalDate.of(2026, 3, 20));
    assertThat(DueDateCalculator.calculate(cliente("Maria", CPF), LocalDate.of(2026, 3, 7)))
        .isEqualTo(LocalDate.of(2026, 3, 20));
  }

  @Test
  @DisplayName("CPF: sexta que é feriado nacional recua para o dia útil anterior")
  void cpfSextaFeriadoRecua() {
    // 19/03 + 15 = sexta 03/04 (Sexta-feira Santa) -> quinta 02/04
    assertThat(DueDateCalculator.calculate(cliente("Maria", CPF), LocalDate.of(2026, 3, 19)))
        .isEqualTo(LocalDate.of(2026, 4, 2));
  }

  @Test
  @DisplayName("Documento é identificado após remover pontuação e espaços")
  void documentoComMascaraEhNormalizado() {
    assertThat(
            DueDateCalculator.calculate(
                cliente("Maria", "123 456 789-09"), LocalDate.of(2026, 3, 2)))
        .isEqualTo(LocalDate.of(2026, 3, 17));
  }

  // ---------------------------------------------------------------------------------------------
  // Documento desconhecido (nulo/tamanho diferente de 11 e 14): 20 dias corridos, sem ajuste
  // ---------------------------------------------------------------------------------------------

  @Test
  @DisplayName("Sem documento válido: +20 dias; fim de semana avança para o próximo dia útil")
  void documentoDesconhecidoUsaRegraPadrao() {
    // 02/03 + 20 = domingo 22/03 -> segunda 23/03
    assertThat(DueDateCalculator.calculate(cliente("ACME", null), LocalDate.of(2026, 3, 2)))
        .isEqualTo(LocalDate.of(2026, 3, 23));
    assertThat(DueDateCalculator.calculate(cliente("ACME", "123"), LocalDate.of(2026, 3, 2)))
        .isEqualTo(LocalDate.of(2026, 3, 23));
  }

  // ---------------------------------------------------------------------------------------------
  // CNPJ sem regra específica: 15 dias corridos; fim de semana/feriado AVANÇA
  // ---------------------------------------------------------------------------------------------

  @Test
  void cnpjSemRegraEspecificaUsa15DiasEAvancaFimDeSemana() {
    // 06/03 + 15 = sábado 21/03 -> segunda 23/03
    assertThat(DueDateCalculator.calculate(cliente("ACME LTDA", CNPJ), LocalDate.of(2026, 3, 6)))
        .isEqualTo(LocalDate.of(2026, 3, 23));
  }

  @Test
  void cnpjSemRegraEspecificaAvancaFeriado() {
    // 06/04 + 15 = terça 21/04 (Tiradentes) -> quarta 22/04
    assertThat(DueDateCalculator.calculate(cliente("ACME LTDA", CNPJ), LocalDate.of(2026, 4, 6)))
        .isEqualTo(LocalDate.of(2026, 4, 22));
  }

  // ---------------------------------------------------------------------------------------------
  // CNPJ com regra por PRIMEIRO NOME (ARQ-05 / AUD-034)
  // ---------------------------------------------------------------------------------------------

  @Test
  @DisplayName("LLINEA: +20 dias, fim de semana recua para a QUINTA anterior")
  void llineaRecuaParaQuinta() {
    // 01/03 + 20 = sábado 21/03 ; 02/03 + 20 = domingo 22/03 -> quinta 19/03
    assertThat(DueDateCalculator.calculate(cliente("LLINEA IND", CNPJ), LocalDate.of(2026, 3, 1)))
        .isEqualTo(LocalDate.of(2026, 3, 19));
    assertThat(DueDateCalculator.calculate(cliente("LLINEA IND", CNPJ), LocalDate.of(2026, 3, 2)))
        .isEqualTo(LocalDate.of(2026, 3, 19));
  }

  @Test
  @DisplayName("APTA: +15 dias, fim de semana recua para a sexta anterior")
  void aptaRecuaParaSexta() {
    // 06/03 + 15 = sábado 21/03 -> sexta 20/03
    assertThat(
            DueDateCalculator.calculate(cliente("APTA COMERCIO", CNPJ), LocalDate.of(2026, 3, 6)))
        .isEqualTo(LocalDate.of(2026, 3, 20));
  }

  @Test
  @DisplayName("INDUSTRIA: +20 dias e SEMPRE vai para a próxima sexta (mesmo em dia útil)")
  void industriaVaiParaProximaSexta() {
    // 02/03 + 20 = domingo 22/03 -> sexta 27/03
    assertThat(
            DueDateCalculator.calculate(cliente("INDUSTRIA XYZ", CNPJ), LocalDate.of(2026, 3, 2)))
        .isEqualTo(LocalDate.of(2026, 3, 27));
    // 04/03 + 20 = terça 24/03 -> sexta 27/03
    assertThat(
            DueDateCalculator.calculate(cliente("INDUSTRIA XYZ", CNPJ), LocalDate.of(2026, 3, 4)))
        .isEqualTo(LocalDate.of(2026, 3, 27));
  }

  @Test
  @DisplayName("ROCA: 15 DIAS ÚTEIS (o dia da confirmação não conta)")
  void rocaContaDiasUteis() {
    assertThat(DueDateCalculator.calculate(cliente("ROCA SA", CNPJ), LocalDate.of(2026, 3, 2)))
        .isEqualTo(LocalDate.of(2026, 3, 23));
  }

  @Test
  @DisplayName("ROCA: feriados nacionais (21/04 e 01/05) não contam como dia útil")
  void rocaPulaFeriados() {
    assertThat(DueDateCalculator.calculate(cliente("ROCA SA", CNPJ), LocalDate.of(2026, 4, 15)))
        .isEqualTo(LocalDate.of(2026, 5, 8));
  }

  // ---------------------------------------------------------------------------------------------
  // Fragilidade da chave "primeiro nome" — registra o comportamento, NÃO o endossa
  // ---------------------------------------------------------------------------------------------

  @Test
  @DisplayName("A comparação do primeiro nome ignora maiúsculas/minúsculas")
  void primeiroNomeIgnoraCaixa() {
    assertThat(DueDateCalculator.calculate(cliente("llinea ind", CNPJ), LocalDate.of(2026, 3, 1)))
        .isEqualTo(LocalDate.of(2026, 3, 19));
  }

  @Test
  @DisplayName("AMBÍGUO: renomear o cliente muda o vencimento (regra segue o nome, não o id)")
  void renomearClienteMudaOVencimento() {
    LocalDate confirmacao = LocalDate.of(2026, 3, 2); // segunda
    LocalDate comRegraLlinea =
        DueDateCalculator.calculate(cliente("LLINEA IND", CNPJ), confirmacao);
    LocalDate aposRenomear =
        DueDateCalculator.calculate(cliente("LLINEA-INDUSTRIA", CNPJ), confirmacao);

    assertThat(comRegraLlinea).isEqualTo(LocalDate.of(2026, 3, 19));
    // "LLINEA-INDUSTRIA" deixa de casar com a chave "LLINEA": cai na regra padrão de CNPJ
    // (15 dias, 02/03 + 15 = 17/03, terça).
    assertThat(aposRenomear).isEqualTo(LocalDate.of(2026, 3, 17));
  }

  @Test
  @DisplayName("AMBÍGUO: acentuação diferente do cadastro não casa com a regra (INDÚSTRIA)")
  void acentoNaoCasaComARegra() {
    LocalDate confirmacao = LocalDate.of(2026, 3, 2);
    // "INDÚSTRIA" != "INDUSTRIA" -> regra padrão de CNPJ (15 dias -> 17/03)
    assertThat(DueDateCalculator.calculate(cliente("INDÚSTRIA XYZ", CNPJ), confirmacao))
        .isEqualTo(LocalDate.of(2026, 3, 17));
  }

  @Test
  @DisplayName("ClientBusinessRules: nome nulo ou sem regra devolve a regra padrão de CNPJ")
  void regraPadraoParaNomeNuloOuDesconhecido() {
    assertThat(ClientBusinessRules.getRuleForCnpjClient(null))
        .isSameAs(ClientBusinessRules.CNPJ_DEFAULT_RULE);
    assertThat(ClientBusinessRules.getRuleForCnpjClient("DESCONHECIDO"))
        .isSameAs(ClientBusinessRules.CNPJ_DEFAULT_RULE);
  }

  @Test
  @DisplayName("ClientBusinessRules: só LLINEA possui template de texto da nota")
  void somenteLlineaTemTextoDeNota() {
    assertThat(
            ClientBusinessRules.getRuleForCnpjClient("LLINEA").buildInvoiceNoteText("AF 1, AF 2"))
        .isEqualTo("Numerações AF: AF 1, AF 2");
    // sem dados adicionais -> null (usa o texto padrão da NF)
    assertThat(ClientBusinessRules.getRuleForCnpjClient("LLINEA").buildInvoiceNoteText("  "))
        .isNull();
    assertThat(ClientBusinessRules.getRuleForCnpjClient("APTA").buildInvoiceNoteText("x")).isNull();
  }
}
