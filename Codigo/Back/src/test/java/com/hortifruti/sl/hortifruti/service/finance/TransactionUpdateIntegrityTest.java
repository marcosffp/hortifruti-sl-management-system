package com.hortifruti.sl.hortifruti.service.finance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.hortifruti.sl.hortifruti.dto.finance.TransactionRequest;
import com.hortifruti.sl.hortifruti.dto.finance.TransactionResponse;
import com.hortifruti.sl.hortifruti.mapper.finance.TransactionMapperImpl;
import com.hortifruti.sl.hortifruti.model.finance.Bank;
import com.hortifruti.sl.hortifruti.model.finance.Category;
import com.hortifruti.sl.hortifruti.model.finance.Statement;
import com.hortifruti.sl.hortifruti.model.finance.Transaction;
import com.hortifruti.sl.hortifruti.model.finance.TransactionType;
import com.hortifruti.sl.hortifruti.repository.finance.TransactionRepository;
import com.hortifruti.sl.hortifruti.service.finance.transaction.TransactionProcessingService;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * PEND-02/PEND-03: a edição de um lançamento NUNCA pode apagar nem inventar metadados bancários
 * ({@code codHistory}, {@code batch}, {@code sourceAgency}) e o documento é opcional. Usa o
 * mapeador gerado de verdade ({@code TransactionMapperImpl}) e um repositório simulado.
 */
class TransactionUpdateIntegrityTest {

  private final TransactionRepository repository = mock(TransactionRepository.class);
  private final TransactionProcessingService service =
      new TransactionProcessingService(repository, new TransactionMapperImpl());

  private Transaction bb; // metadados reais de uma importação do BB
  private Transaction sicoob; // Sicoob grava "" nos três campos
  private Transaction antigo; // registro histórico: campos nulos

  private Transaction base(Bank bank, String cod, String batch, String agency, String document) {
    Statement statement = Statement.builder().bank(bank).build();
    return Transaction.builder()
        .id(1L)
        .statement(statement)
        .transactionDate(LocalDate.of(2026, 12, 1))
        .codHistory(cod)
        .history("Pix recebido")
        .amount(new BigDecimal("150.50"))
        .category(Category.VENDAS_PIX)
        .transactionType(TransactionType.CREDITO)
        .document(document)
        .sourceAgency(agency)
        .batch(batch)
        .hash("hash-original")
        .build();
  }

  @BeforeEach
  void preparar() {
    bb = base(Bank.BANCO_DO_BRASIL, "2606", "00012", "1234", "DOC-77");
    sicoob = base(Bank.SICOOB, "", "", "", "9988");
    antigo = base(Bank.SICOOB, null, null, null, null);
    when(repository.save(any(Transaction.class))).thenAnswer(i -> i.getArgument(0));
  }

  private TransactionRequest pedido(
      String history, String cod, String agency, String batch, String document) {
    return new TransactionRequest(
        LocalDate.of(2026, 12, 1),
        cod,
        history,
        new BigDecimal("150.50"),
        Category.VENDAS_PIX,
        TransactionType.CREDITO,
        document,
        agency,
        batch);
  }

  private TransactionResponse atualizar(Transaction t, TransactionRequest r) {
    when(repository.findById(1L)).thenReturn(Optional.of(t));
    return service.updateTransaction(1L, r);
  }

  // ------------------------------------------------------------------------- resposta

  @Test
  @DisplayName("A resposta traz codHistory, sourceAgency e batch quando existem")
  void respostaTrazOsTresCampos() {
    when(repository.findById(1L)).thenReturn(Optional.of(bb));
    when(repository.save(any(Transaction.class))).thenAnswer(i -> i.getArgument(0));

    TransactionResponse r =
        atualizar(bb, pedido("Pix recebido", "2606", "1234", "00012", "DOC-77"));

    assertThat(r.codHistory()).isEqualTo("2606");
    assertThat(r.sourceAgency()).isEqualTo("1234");
    assertThat(r.batch()).isEqualTo("00012");
    assertThat(r.bank()).isEqualTo(Bank.BANCO_DO_BRASIL);
  }

  @Test
  @DisplayName("Valores nulos continuam nulos e vazios continuam vazios (nada é inventado)")
  void nuloContinuaNuloEVazioContinuaVazio() {
    TransactionResponse antigaResp =
        atualizar(antigo, pedido("Pix recebido", null, null, null, null));
    assertThat(antigaResp.codHistory()).isNull();
    assertThat(antigaResp.sourceAgency()).isNull();
    assertThat(antigaResp.batch()).isNull();

    TransactionResponse sicoobResp = atualizar(sicoob, pedido("Pix recebido", "", "", "", "9988"));
    assertThat(sicoobResp.codHistory()).isEmpty();
    assertThat(sicoobResp.sourceAgency()).isEmpty();
    assertThat(sicoobResp.batch()).isEmpty();
  }

  // ------------------------------------------------------------ regressão do risco de sobrescrita

  @Test
  @DisplayName("REGRESSÃO: editar só o histórico com os metadados devolvidos não os altera")
  void editarCampoNaoRelacionadoPreservaMetadados() {
    atualizar(bb, pedido("Pix de cliente (corrigido)", "2606", "1234", "00012", "DOC-77"));

    assertThat(bb.getHistory()).isEqualTo("Pix de cliente (corrigido)");
    assertThat(bb.getCodHistory()).isEqualTo("2606");
    assertThat(bb.getSourceAgency()).isEqualTo("1234");
    assertThat(bb.getBatch()).isEqualTo("00012");
    assertThat(bb.getHash()).isEqualTo("hash-original");
  }

  @Test
  @DisplayName("REGRESSÃO: metadados AUSENTES no pedido (null) não apagam os valores existentes")
  void nuloNoPedidoNaoApaga() {
    atualizar(bb, pedido("Outro histórico", null, null, null, null));

    assertThat(bb.getCodHistory()).isEqualTo("2606");
    assertThat(bb.getSourceAgency()).isEqualTo("1234");
    assertThat(bb.getBatch()).isEqualTo("00012");
    assertThat(bb.getDocument()).isEqualTo("DOC-77");
    assertThat(bb.getHistory()).isEqualTo("Outro histórico");
  }

  @Test
  @DisplayName("REGRESSÃO: lançamento do Sicoob (metadados vazios) é editável e NÃO vira \"001\"")
  void sicoobEditavelSemDefaultArtificial() {
    atualizar(sicoob, pedido("Pix corrigido", "", "", "", "9988"));

    assertThat(sicoob.getCodHistory()).isEmpty();
    assertThat(sicoob.getSourceAgency()).isEmpty();
    assertThat(sicoob.getBatch()).isEmpty();
    assertThat(sicoob.getHistory()).isEqualTo("Pix corrigido");
  }

  @Test
  @DisplayName("Registro histórico com campos nulos continua editável e nulo")
  void registroAntigoComNulos() {
    atualizar(antigo, pedido("Histórico atualizado", null, null, null, null));

    assertThat(antigo.getCodHistory()).isNull();
    assertThat(antigo.getSourceAgency()).isNull();
    assertThat(antigo.getBatch()).isNull();
    assertThat(antigo.getDocument()).isNull();
    assertThat(antigo.getHistory()).isEqualTo("Histórico atualizado");
  }

  @Test
  @DisplayName("Valor DIFERENTE enviado de propósito é gravado (o usuário pode corrigir)")
  void valorExplicitoEGravado() {
    atualizar(bb, pedido("Pix recebido", "9999", "4321", "77777", "DOC-77"));

    assertThat(bb.getCodHistory()).isEqualTo("9999");
    assertThat(bb.getSourceAgency()).isEqualTo("4321");
    assertThat(bb.getBatch()).isEqualTo("77777");
  }

  @Test
  @DisplayName("O banco do extrato não muda por esta operação")
  void bancoNaoMuda() {
    TransactionResponse r =
        atualizar(bb, pedido("Pix recebido", "2606", "1234", "00012", "DOC-77"));

    assertThat(r.bank()).isEqualTo(Bank.BANCO_DO_BRASIL);
    assertThat(bb.getStatement().getBank()).isEqualTo(Bank.BANCO_DO_BRASIL);
  }

  // --------------------------------------------------------------------------- documento

  @Test
  @DisplayName("Documento preenchido é gravado (com trim)")
  void documentoPreenchido() {
    atualizar(sicoob, pedido("Pix recebido", "", "", "", "  NF-123  "));
    assertThat(sicoob.getDocument()).isEqualTo("NF-123");
  }

  @Test
  @DisplayName("Documento em branco LIMPA o documento (edição sem documento é permitida)")
  void documentoEmBrancoLimpa() {
    atualizar(bb, pedido("Pix recebido", "2606", "1234", "00012", ""));
    assertThat(bb.getDocument()).isNull();
  }

  @Test
  @DisplayName("Documento só com espaços não é gravado como espaços")
  void documentoSoEspacos() {
    atualizar(bb, pedido("Pix recebido", "2606", "1234", "00012", "     "));
    assertThat(bb.getDocument()).isNull();
  }

  @Test
  @DisplayName("Documento ausente (null) não altera o documento existente")
  void documentoNuloNaoAltera() {
    atualizar(bb, pedido("Pix recebido", "2606", "1234", "00012", null));
    assertThat(bb.getDocument()).isEqualTo("DOC-77");
  }

  @Test
  @DisplayName("Lançamento sem documento (histórico) é editável")
  void semDocumentoEditavel() {
    TransactionResponse r = atualizar(antigo, pedido("Editado", null, null, null, ""));

    assertThat(antigo.getDocument()).isNull();
    assertThat(r.document()).isNull();
    assertThat(r.history()).isEqualTo("Editado");
  }
}
