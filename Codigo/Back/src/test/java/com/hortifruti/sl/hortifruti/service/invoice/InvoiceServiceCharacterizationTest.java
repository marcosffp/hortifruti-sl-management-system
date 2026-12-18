package com.hortifruti.sl.hortifruti.service.invoice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import com.hortifruti.sl.hortifruti.dto.invoice.InvoiceCancelResponse;
import com.hortifruti.sl.hortifruti.dto.invoice.InvoiceResponse;
import com.hortifruti.sl.hortifruti.dto.invoice.InvoiceResponseGet;
import com.hortifruti.sl.hortifruti.dto.purchase.OpenInvoiceResponse;
import com.hortifruti.sl.hortifruti.service.purchase.combinedscore.CombinedScoreService;
import java.lang.reflect.Method;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/**
 * TESTE DE CARACTERIZAÇÃO (Etapa 0) de {@link InvoiceService}: hoje a classe é uma fachada que só
 * delega (AUD-032) e envolve cada chamada em {@code @Transactional} (jakarta) — inclusive as que
 * fazem apenas HTTP (AUD-012 / ARQ-01). Estes testes fixam a delegação 1:1 e o conjunto de métodos
 * transacionais, para que a Etapa 1 saiba exatamente o que está removendo/alterando.
 */
@ExtendWith(MockitoExtension.class)
class InvoiceServiceCharacterizationTest {

  @Mock IssueInvoice issueInvoiceService;
  @Mock InvoiceQuery invoiceQueryService;
  @Mock DanfeXmlService danfeXmlService;
  @Mock InvoiceCancelService invoiceCancelService;
  @Mock FiscalNoteXmlStorageService fiscalNoteXmlStorageService;
  @Mock CombinedScoreService combinedScoreService;

  @InjectMocks InvoiceService service;

  @Test
  void issueInvoiceDelegaParaIssueInvoice() {
    InvoiceResponse esperado = new InvoiceResponse("ref", "processando_autorizacao");
    when(issueInvoiceService.issueInvoice(1L, "dados")).thenReturn(esperado);

    assertThat(service.issueInvoice(1L, "dados")).isSameAs(esperado);
    verify(issueInvoiceService).issueInvoice(1L, "dados");
  }

  @Test
  void consultInvoiceDelegaParaInvoiceQuery() {
    InvoiceResponseGet esperado = org.mockito.Mockito.mock(InvoiceResponseGet.class);
    when(invoiceQueryService.consultInvoice("ref")).thenReturn(esperado);

    assertThat(service.consultInvoice("ref")).isSameAs(esperado);
  }

  @Test
  void reconcileDelegaParaInvoiceQuery() {
    when(invoiceQueryService.reconcileInvoiceStatus(5L)).thenReturn("ok");

    assertThat(service.reconcileInvoiceStatus(5L)).isEqualTo("ok");
  }

  @Test
  void downloadsDelegamParaDanfeXmlService() {
    FiscalFileDownload danfe =
        new FiscalFileDownload(new byte[] {1}, FiscalFileDownload.PDF, "d.pdf");
    FiscalFileDownload xml =
        new FiscalFileDownload(new byte[] {2}, FiscalFileDownload.XML, "x.xml");
    when(danfeXmlService.downloadDanfe("ref")).thenReturn(danfe);
    when(danfeXmlService.downloadXml("ref")).thenReturn(xml);

    assertThat(service.downloadDanfe("ref")).isSameAs(danfe);
    assertThat(service.downloadXml("ref")).isSameAs(xml);
  }

  @Test
  @DisplayName("cancelInvoice(ref, justificativa) delega para a sobrecarga de DOIS argumentos")
  void cancelamentoSimplesUsaSobrecargaDeDoisArgumentos() {
    InvoiceCancelResponse esperado = org.mockito.Mockito.mock(InvoiceCancelResponse.class);
    when(invoiceCancelService.cancelInvoice("ref", "just")).thenReturn(esperado);

    assertThat(service.cancelInvoice("ref", "just")).isSameAs(esperado);
    verify(invoiceCancelService).cancelInvoice("ref", "just");
    verifyNoMoreInteractions(invoiceCancelService);
  }

  @Test
  @DisplayName("cancelInvoice(ref, justificativa, extemporaneo) repassa o flag")
  void cancelamentoExtemporaneoRepassaFlag() {
    InvoiceCancelResponse esperado = org.mockito.Mockito.mock(InvoiceCancelResponse.class);
    when(invoiceCancelService.cancelInvoice("ref", "just", true)).thenReturn(esperado);

    assertThat(service.cancelInvoice("ref", "just", true)).isSameAs(esperado);
  }

  @Test
  void listagensDelegam() {
    when(fiscalNoteXmlStorageService.findByPeriod(
            LocalDate.of(2026, 1, 1), LocalDate.of(2026, 1, 31)))
        .thenReturn(List.of());
    List<OpenInvoiceResponse> abertas = List.of();
    when(combinedScoreService.listOpenInvoiceOnlyScores()).thenReturn(abertas);

    assertThat(
            service.findFiscalNoteXmlsByPeriod(LocalDate.of(2026, 1, 1), LocalDate.of(2026, 1, 31)))
        .isEmpty();
    assertThat(service.listOpenInvoiceOnlyScores()).isSameAs(abertas);
  }

  @Test
  void getStoredXmlContentDelegaSemTransacao() {
    when(fiscalNoteXmlStorageService.getXmlContent("ref")).thenReturn(new byte[] {1, 2});

    assertThat(service.getStoredXmlContent("ref")).containsExactly(1, 2);
  }

  // ---------------------------------------------------------------------------------------------
  // Estrutura transacional atual (ARQ-01 / AUD-012 / AUD-032 / TRX-07)
  // ---------------------------------------------------------------------------------------------

  @Test
  @DisplayName(
      "ETAPA 1: só os métodos de leitura local são @Transactional; os que chamam a Focus NFe não")
  void conjuntoDeMetodosTransacionais() {
    List<String> transacionais =
        Arrays.stream(InvoiceService.class.getDeclaredMethods())
            .filter(m -> java.lang.reflect.Modifier.isPublic(m.getModifiers()))
            .filter(
                m ->
                    m.isAnnotationPresent(
                        org.springframework.transaction.annotation.Transactional.class))
            .map(Method::getName)
            .distinct()
            .sorted()
            .toList();

    // findFiscalNoteXmlsByPeriod deixou de ser transacional: a reconciliação de XMLs faz HTTP e
    // o armazenamento agora separa comunicação de persistência (FiscalNoteXmlStorageService).
    assertThat(transacionais).containsExactly("listOpenInvoiceOnlyScores");
  }

  @Test
  @DisplayName(
      "ETAPA 1: nenhum método usa jakarta.transaction.Transactional (padronização no Spring)")
  void nenhumMetodoUsaTransactionalJakarta() {
    boolean algum =
        Arrays.stream(InvoiceService.class.getDeclaredMethods())
            .anyMatch(m -> m.isAnnotationPresent(jakarta.transaction.Transactional.class));

    assertThat(algum).isFalse();
  }
}
