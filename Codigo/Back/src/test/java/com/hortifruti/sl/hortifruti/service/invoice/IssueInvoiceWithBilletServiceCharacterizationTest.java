package com.hortifruti.sl.hortifruti.service.invoice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.hortifruti.sl.hortifruti.dto.invoice.InvoiceCancelResponse;
import com.hortifruti.sl.hortifruti.dto.invoice.InvoiceResponse;
import com.hortifruti.sl.hortifruti.dto.invoice.InvoiceResponseGet;
import com.hortifruti.sl.hortifruti.dto.invoice.InvoiceWithBilletResponse;
import com.hortifruti.sl.hortifruti.exception.invoice.InvoiceException;
import com.hortifruti.sl.hortifruti.exception.purchase.BilletMayExistException;
import com.hortifruti.sl.hortifruti.exception.purchase.CombinedScoreException;
import com.hortifruti.sl.hortifruti.service.billet.BilletPdf;
import com.hortifruti.sl.hortifruti.service.billet.BilletService;
import com.hortifruti.sl.hortifruti.service.operation.OperatorAlertService;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.ExecutionException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/**
 * Testes do fluxo NF + boleto ({@link IssueInvoiceWithBilletService}). Etapa 1: a espera entre
 * consultas virou {@link PollingPause} injetável — os cenários que custavam ~10 s reais cada
 * (@Tag("slow")) agora são instantâneos, e o AUD-003 (b) foi INVERTIDO: a mensagem não afirma mais
 * "cancelada" quando o cancelamento falhou.
 */
@ExtendWith(MockitoExtension.class)
class IssueInvoiceWithBilletServiceCharacterizationTest {

  @Mock InvoiceService invoiceService;
  @Mock BilletService billetService;

  private final List<Long> pausas = new ArrayList<>();
  private final OperatorAlertService alertas = mock(OperatorAlertService.class);
  private IssueInvoiceWithBilletService service;

  @BeforeEach
  void setUp() {
    service =
        new IssueInvoiceWithBilletService(
            invoiceService, billetService, pausas::add, true, alertas);
  }

  private void stubAteGerarBoleto() throws Exception {
    when(invoiceService.issueInvoice(1L, ""))
        .thenReturn(new InvoiceResponse("ref-1", "autorizado"));
    when(invoiceService.consultInvoice("ref-1")).thenReturn(infoComNumero("12345"));
    when(invoiceService.downloadDanfe("ref-1")).thenReturn(arquivo((byte) 1));
    when(invoiceService.downloadXml("ref-1")).thenReturn(arquivo((byte) 2));
  }

  @Test
  @DisplayName("H-03 RESOLVIDO: boleto emitido mas NÃO registrado => a NF é MANTIDA (não cancela)")
  void boletoEmitidoNaoRegistradoMantemANota() throws Exception {
    stubAteGerarBoleto();
    when(billetService.generateBillet(1L, "12345", null))
        .thenThrow(new BilletMayExistException("O boleto FOI emitido com sucesso no Sicoob", null));

    assertThatThrownBy(() -> service.issueInvoiceAndBillet(1L, "", null))
        .isInstanceOf(InvoiceException.class)
        .hasMessageContaining("foi MANTIDA")
        .hasMessageContaining("ref-1")
        .hasMessageContaining("NÃO emita outra nota nem outro boleto");

    verify(invoiceService, never()).cancelInvoice(anyString(), anyString());
    // alerta ATIVO aos gestores (e-mail), além da mensagem ao operador
    verify(alertas).invoiceKeptWithoutBillet(eq(1L), eq("ref-1"), anyString());
  }

  @Test
  @DisplayName("H-03 RESOLVIDO: resultado do boleto INCERTO (timeout) => a NF é MANTIDA")
  void boletoIncertoMantemANota() throws Exception {
    stubAteGerarBoleto();
    when(billetService.generateBillet(1L, "12345", null))
        .thenThrow(new BilletMayExistException("resultado no Sicoob é incerto", null));

    assertThatThrownBy(() -> service.issueInvoiceAndBillet(1L, "", null))
        .isInstanceOf(InvoiceException.class)
        .hasMessageContaining("foi MANTIDA");

    verify(invoiceService, never()).cancelInvoice(anyString(), anyString());
  }

  @Test
  @DisplayName(
      "Boleto comprovadamente NÃO criado (recusa) => a NF continua sendo cancelada (regra anterior)")
  void boletoRecusadoCancelaANota() throws Exception {
    stubAteGerarBoleto();
    when(billetService.generateBillet(1L, "12345", null))
        .thenThrow(new CombinedScoreException("Erro ao gerar o boleto: recusado pelo Sicoob"));
    when(invoiceService.cancelInvoice(anyString(), anyString()))
        .thenReturn(new InvoiceCancelResponse("ref-1", "CANCELADO", "ok"));

    assertThatThrownBy(() -> service.issueInvoiceAndBillet(1L, "", null))
        .isInstanceOf(InvoiceException.class)
        .hasMessageContaining("foi cancelada automaticamente");

    verify(invoiceService).cancelInvoice(eq("ref-1"), anyString());
  }

  @Test
  @DisplayName(
      "Política configurável: com keep=false volta ao comportamento antigo (cancela a NF mesmo assim)")
  void politicaAntigaViaConfiguracao() throws Exception {
    service =
        new IssueInvoiceWithBilletService(
            invoiceService, billetService, pausas::add, false, alertas);
    stubAteGerarBoleto();
    when(billetService.generateBillet(1L, "12345", null))
        .thenThrow(new BilletMayExistException("incerto", null));
    when(invoiceService.cancelInvoice(anyString(), anyString()))
        .thenReturn(new InvoiceCancelResponse("ref-1", "CANCELADO", "ok"));

    assertThatThrownBy(() -> service.issueInvoiceAndBillet(1L, "", null))
        .isInstanceOf(InvoiceException.class)
        .hasMessageContaining("foi cancelada automaticamente");
    verify(invoiceService).cancelInvoice(eq("ref-1"), anyString());
    org.mockito.Mockito.verifyNoInteractions(
        alertas); // NF cancelada: nada a alertar sobre "NF sem boleto"
  }

  @Test
  @DisplayName("Falha ao baixar DANFE/XML (boleto nem tentado) => a NF é cancelada como antes")
  void falhaAntesDoBoletoCancelaANota() throws Exception {
    when(invoiceService.issueInvoice(1L, ""))
        .thenReturn(new InvoiceResponse("ref-1", "autorizado"));
    when(invoiceService.consultInvoice("ref-1")).thenReturn(infoComNumero("12345"));
    when(invoiceService.downloadDanfe("ref-1")).thenThrow(new InvoiceException("danfe fora"));
    when(invoiceService.cancelInvoice(anyString(), anyString()))
        .thenReturn(new InvoiceCancelResponse("ref-1", "CANCELADO", "ok"));

    assertThatThrownBy(() -> service.issueInvoiceAndBillet(1L, "", null))
        .isInstanceOf(InvoiceException.class)
        .hasMessageContaining("foi cancelada automaticamente");
    verifyNoInteractions(billetService);
  }

  private static FiscalFileDownload arquivo(byte... bytes) {
    return new FiscalFileDownload(bytes, FiscalFileDownload.PDF, "arquivo.pdf");
  }

  private static InvoiceResponseGet infoComNumero(String numero) {
    return new InvoiceResponseGet(
        "ACME", BigDecimal.TEN, "autorizado", "2026-03-02", numero, "ref-1");
  }

  // ---------------------------------------------------------------------------------------------
  // Rápidos (não alcançam a espera pelo número da NF)
  // ---------------------------------------------------------------------------------------------

  @Test
  @DisplayName(
      "Falha na emissão da NF: propaga a exceção original, NÃO cancela nada e NÃO gera boleto")
  void falhaNaEmissaoDaNotaNaoTentaCompensar() {
    InvoiceException erro = new InvoiceException("Sefaz rejeitou");
    when(invoiceService.issueInvoice(1L, "")).thenThrow(erro);

    assertThatThrownBy(() -> service.issueInvoiceAndBillet(1L, "", null)).isSameAs(erro);

    verify(invoiceService, never()).cancelInvoice(anyString(), anyString());
    verifyNoInteractions(billetService);
  }

  @Test
  @DisplayName("Versão @Async: RuntimeException vira CompletableFuture falhado (não lança direto)")
  void asyncConverteExcecaoEmFuturoFalhado() {
    InvoiceException erro = new InvoiceException("Sefaz rejeitou");
    when(invoiceService.issueInvoice(1L, "")).thenThrow(erro);

    var futuro = service.issueInvoiceAndBilletAsync(1L, "", null);

    assertThat(futuro).isCompletedExceptionally();
    assertThatThrownBy(futuro::get).isInstanceOf(ExecutionException.class).hasCause(erro);
  }

  // ---------------------------------------------------------------------------------------------
  // Cenários que alcançam a espera pelo número da NF (agora instantâneos: pausa injetada)
  // ---------------------------------------------------------------------------------------------

  @Test
  @DisplayName("Sucesso: NF + DANFE + XML + boleto em Base64; o número do boleto é o número da NF")
  void sucessoDevolveTudoEmBase64() throws Exception {
    when(invoiceService.issueInvoice(1L, "dados"))
        .thenReturn(new InvoiceResponse("ref-1", "processando_autorizacao"));
    when(invoiceService.consultInvoice("ref-1")).thenReturn(infoComNumero("12345"));
    when(invoiceService.downloadDanfe("ref-1")).thenReturn(arquivo((byte) 1));
    when(invoiceService.downloadXml("ref-1")).thenReturn(arquivo((byte) 2));
    when(billetService.generateBillet(1L, "12345", "2026-04-10"))
        .thenReturn(new BilletPdf(new byte[] {3}, "BOL.pdf"));

    InvoiceWithBilletResponse resposta = service.issueInvoiceAndBillet(1L, "dados", "2026-04-10");

    assertThat(resposta.invoiceRef()).isEqualTo("ref-1");
    assertThat(resposta.invoiceNumber()).isEqualTo("12345");
    assertThat(resposta.billetNumber()).isEqualTo("12345");
    assertThat(resposta.danfeBase64())
        .isEqualTo(Base64.getEncoder().encodeToString(new byte[] {1}));
    assertThat(resposta.xmlBase64()).isEqualTo(Base64.getEncoder().encodeToString(new byte[] {2}));
    assertThat(resposta.billetBase64())
        .isEqualTo(Base64.getEncoder().encodeToString(new byte[] {3}));
    verify(invoiceService, never()).cancelInvoice(anyString(), anyString());
  }

  @Test
  @DisplayName(
      "AUD-003 (b) INVERTIDO: se o cancelamento da NF falha, a mensagem NÃO afirma que foi cancelada")
  void falhaNoCancelamentoDaNotaNaoAfirmaCancelamento() throws Exception {
    when(invoiceService.issueInvoice(1L, ""))
        .thenReturn(new InvoiceResponse("ref-1", "autorizado"));
    when(invoiceService.consultInvoice("ref-1")).thenReturn(infoComNumero("12345"));
    when(invoiceService.downloadDanfe("ref-1")).thenReturn(arquivo((byte) 1));
    when(invoiceService.downloadXml("ref-1")).thenReturn(arquivo((byte) 2));
    when(billetService.generateBillet(1L, "12345", null))
        .thenThrow(new CombinedScoreException("Sicoob indisponível"));
    when(invoiceService.cancelInvoice(anyString(), anyString()))
        .thenThrow(new InvoiceException("prazo de cancelamento expirado"));

    assertThatThrownBy(() -> service.issueInvoiceAndBillet(1L, "", null))
        .isInstanceOf(InvoiceException.class)
        .hasMessageContaining("NÃO foi possível cancelá-la automaticamente")
        .hasMessageContaining("prazo de cancelamento expirado")
        .hasMessageContaining("ref-1")
        .hasMessageContaining("Sicoob indisponível")
        .hasMessageNotContaining("foi cancelada automaticamente");
  }

  @Test
  @DisplayName(
      "Cancelamento de compensação ainda em PROCESSAMENTO na Sefaz: mensagem diz isso, não 'cancelada'")
  void cancelamentoEmProcessamentoNaoAfirmaCancelamento() throws Exception {
    when(invoiceService.issueInvoice(1L, ""))
        .thenReturn(new InvoiceResponse("ref-1", "autorizado"));
    when(invoiceService.consultInvoice("ref-1")).thenReturn(infoComNumero("12345"));
    when(invoiceService.downloadDanfe("ref-1")).thenReturn(arquivo((byte) 1));
    when(invoiceService.downloadXml("ref-1")).thenReturn(arquivo((byte) 2));
    when(billetService.generateBillet(1L, "12345", null))
        .thenThrow(new CombinedScoreException("Sicoob indisponível"));
    when(invoiceService.cancelInvoice(anyString(), anyString()))
        .thenReturn(new InvoiceCancelResponse("ref-1", "PROCESSANDO", "em processamento"));

    assertThatThrownBy(() -> service.issueInvoiceAndBillet(1L, "", null))
        .isInstanceOf(InvoiceException.class)
        .hasMessageContaining("ainda está em processamento")
        .hasMessageNotContaining("foi cancelada automaticamente");
  }

  @Test
  @DisplayName("Número da NF nunca disponível: espera 12 × 10 s (sem dormir de verdade) e compensa")
  void numeroIndisponivelEsgotaTentativasENaoDormeDeVerdade() throws Exception {
    when(invoiceService.issueInvoice(1L, ""))
        .thenReturn(new InvoiceResponse("ref-1", "autorizado"));
    when(invoiceService.consultInvoice("ref-1")).thenReturn(infoComNumero(null));
    when(invoiceService.cancelInvoice(anyString(), anyString()))
        .thenReturn(new InvoiceCancelResponse("ref-1", "CANCELADO", "ok"));

    assertThatThrownBy(() -> service.issueInvoiceAndBillet(1L, "", null))
        .isInstanceOf(InvoiceException.class)
        .hasMessageContaining("número da nota fiscal não ficou disponível");

    assertThat(pausas).hasSize(12).containsOnly(10_000L);
    verifyNoInteractions(billetService);
  }
}
