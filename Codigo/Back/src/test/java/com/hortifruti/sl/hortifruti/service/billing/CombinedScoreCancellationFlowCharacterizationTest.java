package com.hortifruti.sl.hortifruti.service.billing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.hortifruti.sl.hortifruti.exception.billet.BilletException;
import com.hortifruti.sl.hortifruti.exception.invoice.InvoiceException;
import com.hortifruti.sl.hortifruti.exception.purchase.CombinedScoreException;
import com.hortifruti.sl.hortifruti.model.purchase.CombinedScore;
import com.hortifruti.sl.hortifruti.model.purchase.Status;
import com.hortifruti.sl.hortifruti.service.billet.BilletCancelResult;
import com.hortifruti.sl.hortifruti.service.billet.BilletService;
import com.hortifruti.sl.hortifruti.service.invoice.InvoiceService;
import com.hortifruti.sl.hortifruti.service.purchase.combinedscore.CombinedScoreService;
import java.io.IOException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/**
 * Caracteriza o fluxo de cancelamento de agrupamento (NF-e → boleto → registro local) ANTES da
 * Etapa 2.1-c. Estes testes descrevem o comportamento atual (mensagens, ordem e releitura) e devem
 * continuar verdes, sem alteração de asserções, depois de mover a classe de pacote.
 */
@ExtendWith(MockitoExtension.class)
class CombinedScoreCancellationFlowCharacterizationTest {

  @Mock CombinedScoreService combinedScoreService;
  @Mock InvoiceService invoiceService;
  @Mock BilletService billetService;
  @Mock CombinedScoreHardDeleteService hardDelete;
  @InjectMocks CombinedScoreCancellationService service;

  private static CombinedScore score(
      Long id, Status status, boolean nf, boolean boleto, String ref) {
    return CombinedScore.builder()
        .id(id)
        .status(status)
        .hasInvoice(nf)
        .hasBillet(boleto)
        .invoiceRef(ref)
        .build();
  }

  @Test
  @DisplayName("PAGO: recusa antes de qualquer chamada externa ou limpeza")
  void pagoRecusa() {
    when(combinedScoreService.findById(1L)).thenReturn(score(1L, Status.PAGO, true, true, "r"));

    assertThatThrownBy(() -> service.cancelGrouping(1L))
        .isInstanceOf(CombinedScoreException.class)
        .hasMessageContaining("pagamento deste agrupamento (id 1) já foi confirmado");

    verifyNoInteractions(invoiceService, billetService, hardDelete);
  }

  @Test
  @DisplayName(
      "NF e boleto: cancela a NF (extemporâneo=true) ANTES do boleto, relê o agrupamento entre as etapas e só então marca o local")
  void ordemNfBoletoLocal() throws Exception {
    CombinedScore antes = score(2L, Status.PENDENTE, true, true, "ref-9");
    CombinedScore depois = score(2L, Status.PENDENTE, false, true, "ref-9");
    when(combinedScoreService.findById(2L)).thenReturn(antes, depois);
    when(hardDelete.hadDocument(antes)).thenReturn(true);
    when(billetService.cancelBillet(2L))
        .thenReturn(new BilletCancelResult(BilletCancelResult.Outcome.BAIXA_ACEITA_COM_CORPO, ""));

    service.cancelGrouping(2L);

    InOrder o = inOrder(invoiceService, billetService, hardDelete);
    o.verify(invoiceService).cancelInvoice("ref-9", "Cancelamento extemporâneo", true);
    o.verify(billetService).cancelBillet(2L);
    o.verify(hardDelete).cancelLogically(2L);
    verify(hardDelete, never()).hardDeleteLocally(anyLong());
  }

  @Test
  @DisplayName("O boleto só é cancelado se o agrupamento RELIDO ainda tem boleto")
  void boletoDependeDaReleitura() throws Exception {
    CombinedScore antes = score(3L, Status.PENDENTE, true, true, "ref-1");
    CombinedScore depois = score(3L, Status.CANCELADO, false, false, "ref-1");
    when(combinedScoreService.findById(3L)).thenReturn(antes, depois);
    when(hardDelete.hadDocument(antes)).thenReturn(true);

    service.cancelGrouping(3L);

    verify(billetService, never()).cancelBillet(anyLong());
    verify(hardDelete).cancelLogically(3L);
  }

  @Test
  @DisplayName("hasInvoice sem invoiceRef: pula o cancelamento externo da NF e segue")
  void notaSemRefEPulada() throws Exception {
    CombinedScore cs = score(4L, Status.PENDENTE, true, false, " ");
    when(combinedScoreService.findById(4L)).thenReturn(cs);
    when(hardDelete.hadDocument(cs)).thenReturn(true);

    service.cancelGrouping(4L);

    verify(invoiceService, never()).cancelInvoice(anyString(), anyString(), anyBoolean());
    verify(hardDelete).cancelLogically(4L);
  }

  @Test
  @DisplayName(
      "Falha ao cancelar a NF: CombinedScoreException com a causa e orientação fiscal; nada local é alterado e o boleto não é tocado")
  void falhaNaNota() throws Exception {
    CombinedScore cs = score(5L, Status.PENDENTE, true, true, "ref-5");
    when(combinedScoreService.findById(5L)).thenReturn(cs);
    when(hardDelete.hadDocument(cs)).thenReturn(true);
    InvoiceException causa = new InvoiceException("prazo expirado");
    when(invoiceService.cancelInvoice("ref-5", "Cancelamento extemporâneo", true)).thenThrow(causa);

    assertThatThrownBy(() -> service.cancelGrouping(5L))
        .isInstanceOf(CombinedScoreException.class)
        .hasMessageContaining(
            "a nota fiscal (ref ref-5) não pôde ser cancelada na Sefaz (prazo expirado)")
        .hasMessageContaining("carta de correção ou uma nota de devolução")
        .hasCause(causa);

    verify(billetService, never()).cancelBillet(anyLong());
    verify(hardDelete, never()).cancelLogically(anyLong());
    verify(hardDelete, never()).hardDeleteLocally(anyLong());
  }

  @Test
  @DisplayName("Boleto 409 (em baixa/liquidação): recusa o cancelamento do agrupamento")
  void boletoConflito() throws Exception {
    CombinedScore cs = score(6L, Status.PENDENTE, false, true, null);
    when(combinedScoreService.findById(6L)).thenReturn(cs);
    when(hardDelete.hadDocument(cs)).thenReturn(true);
    when(billetService.cancelBillet(6L))
        .thenReturn(
            new BilletCancelResult(
                BilletCancelResult.Outcome.EM_PROCESSO_DE_BAIXA_OU_LIQUIDACAO, "x"));

    assertThatThrownBy(() -> service.cancelGrouping(6L))
        .isInstanceOf(CombinedScoreException.class)
        .hasMessage(
            "Não é possível cancelar o agrupamento: o boleto já está em processo de"
                + " baixa/liquidação no Sicoob e não pode mais ser cancelado.");

    verify(hardDelete, never()).cancelLogically(anyLong());
  }

  @Test
  @DisplayName(
      "BilletException e IOException viram CombinedScoreException 'não pôde ser baixado no Sicoob'")
  void boletoFalhas() throws Exception {
    CombinedScore cs = score(7L, Status.PENDENTE, false, true, null);
    when(combinedScoreService.findById(7L)).thenReturn(cs);
    when(hardDelete.hadDocument(cs)).thenReturn(true);
    when(billetService.cancelBillet(7L))
        .thenThrow(new BilletException("indisponível"))
        .thenThrow(new IOException("timeout"));

    assertThatThrownBy(() -> service.cancelGrouping(7L))
        .isInstanceOf(CombinedScoreException.class)
        .hasMessage(
            "Não é possível cancelar o agrupamento: o boleto não pôde ser baixado no Sicoob"
                + " (indisponível).");
    assertThatThrownBy(() -> service.cancelGrouping(7L))
        .isInstanceOf(CombinedScoreException.class)
        .hasMessageContaining("(timeout)")
        .hasCauseInstanceOf(IOException.class);

    verify(hardDelete, never()).cancelLogically(anyLong());
  }

  @Test
  @DisplayName(
      "hadDocument é decidido sobre o snapshot inicial OU o relido: documento só no snapshot inicial já basta para cancelamento lógico")
  void hadDocumentInicialPrevalece() {
    CombinedScore antes = score(8L, Status.PENDENTE, false, false, null);
    CombinedScore depois = score(8L, Status.PENDENTE, false, false, null);
    when(combinedScoreService.findById(8L)).thenReturn(antes, depois);
    when(hardDelete.hadDocument(antes)).thenReturn(true);

    service.cancelGrouping(8L);

    verify(hardDelete).cancelLogically(8L);
    verify(hardDelete, never()).hardDeleteLocally(anyLong());
    assertThat(antes.getStatus()).isEqualTo(Status.PENDENTE);
    verify(invoiceService, never()).cancelInvoice(anyString(), anyString(), anyBoolean());
    verify(invoiceService, never()).cancelInvoice(any(), any());
  }
}
