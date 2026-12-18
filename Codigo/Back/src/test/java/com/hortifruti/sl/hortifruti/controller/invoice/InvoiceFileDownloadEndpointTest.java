package com.hortifruti.sl.hortifruti.controller.invoice;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.hortifruti.sl.hortifruti.integration.focus.FocusNfeApiClient;
import com.hortifruti.sl.hortifruti.service.invoice.DanfeXmlService;
import com.hortifruti.sl.hortifruti.service.invoice.FiscalNoteXmlStorageService;
import com.hortifruti.sl.hortifruti.service.invoice.InvoiceCancelService;
import com.hortifruti.sl.hortifruti.service.invoice.InvoiceQuery;
import com.hortifruti.sl.hortifruti.service.invoice.InvoiceService;
import com.hortifruti.sl.hortifruti.service.invoice.IssueInvoice;
import com.hortifruti.sl.hortifruti.service.invoice.IssueInvoiceWithBilletService;
import com.hortifruti.sl.hortifruti.service.invoice.annulment.InvoiceAnnulmentService;
import com.hortifruti.sl.hortifruti.service.purchase.combinedscore.CombinedScoreService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/**
 * Contrato HTTP de {@code GET /invoices/{ref}/danfe} e {@code /xml/download} de ponta a ponta
 * (controller → InvoiceService → DanfeXmlService reais; Focus e armazenamento simulados). Os
 * headers foram capturados contra o código ANTES de o service deixar de devolver {@code
 * ResponseEntity} (Etapa 2.3): precisam ser byte a byte os mesmos.
 */
class InvoiceFileDownloadEndpointTest {

  FocusNfeApiClient focus = mock(FocusNfeApiClient.class);
  FiscalNoteXmlStorageService storage = mock(FiscalNoteXmlStorageService.class);
  MockMvc mvc;

  @BeforeEach
  void setUp() {
    DanfeXmlService danfeXml = new DanfeXmlService(focus, storage);
    InvoiceService invoiceService =
        new InvoiceService(
            mock(IssueInvoice.class),
            mock(InvoiceQuery.class),
            danfeXml,
            mock(InvoiceCancelService.class),
            storage,
            mock(CombinedScoreService.class));
    mvc =
        MockMvcBuilders.standaloneSetup(
                new InvoiceController(
                    invoiceService,
                    mock(IssueInvoiceWithBilletService.class),
                    mock(InvoiceAnnulmentService.class)))
            .build();
  }

  @Test
  @DisplayName(
      "DANFE já armazenado: PDF com Content-Type e Content-Disposition fixos, sem ir à Focus")
  void danfeArmazenado() throws Exception {
    when(storage.getDanfeContent("ref-1")).thenReturn(new byte[] {1, 2, 3});

    mvc.perform(get("/invoices/ref-1/danfe"))
        .andExpect(status().isOk())
        .andExpect(header().string("Content-Type", "application/pdf"))
        .andExpect(
            header().string("Content-Disposition", "attachment; filename=\"danfe-ref-1.pdf\""))
        .andExpect(content().bytes(new byte[] {1, 2, 3}));
    verify(focus, never()).sendGetRequest(any(), eq(1));
  }

  @Test
  @DisplayName(
      "XML: baixa da Focus, devolve application/xml com nome nota-fiscal-<ref>.xml e salva se ausente")
  void xmlBaixadoDaFocus() throws Exception {
    when(focus.sendGetRequest("ref-2", 1))
        .thenReturn("{\"status\":\"autorizado\",\"caminho_xml_nota_fiscal\":\"/xml/ref-2.xml\"}");
    when(focus.downloadFile(eq("/xml/ref-2.xml"), any())).thenReturn(new byte[] {9, 8});

    mvc.perform(get("/invoices/ref-2/xml/download"))
        .andExpect(status().isOk())
        .andExpect(header().string("Content-Type", "application/xml"))
        .andExpect(
            header()
                .string("Content-Disposition", "attachment; filename=\"nota-fiscal-ref-2.xml\""))
        .andExpect(content().bytes(new byte[] {9, 8}));
    verify(storage).saveIfAbsent("ref-2", new byte[] {9, 8});
  }

  @Test
  @DisplayName("falha ao salvar o XML no banco não impede o download")
  void falhaAoSalvarNaoImpede() throws Exception {
    when(focus.sendGetRequest("ref-3", 1))
        .thenReturn("{\"status\":\"autorizado\",\"caminho_xml_nota_fiscal\":\"/x.xml\"}");
    when(focus.downloadFile(eq("/x.xml"), any())).thenReturn(new byte[] {7});
    doThrow(new RuntimeException("db fora")).when(storage).saveIfAbsent(any(), any());

    mvc.perform(get("/invoices/ref-3/xml/download"))
        .andExpect(status().isOk())
        .andExpect(content().bytes(new byte[] {7}));
  }
}
