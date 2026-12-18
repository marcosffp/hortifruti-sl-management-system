package com.hortifruti.sl.hortifruti.service.invoice;

import com.hortifruti.sl.hortifruti.dto.invoice.FiscalNoteXmlStorageResponse;
import com.hortifruti.sl.hortifruti.dto.invoice.InvoiceCancelResponse;
import com.hortifruti.sl.hortifruti.dto.invoice.InvoiceResponse;
import com.hortifruti.sl.hortifruti.dto.invoice.InvoiceResponseGet;
import com.hortifruti.sl.hortifruti.dto.purchase.OpenInvoiceResponse;
import com.hortifruti.sl.hortifruti.service.purchase.combinedscore.CombinedScoreService;
import java.time.LocalDate;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Fachada dos casos de uso de NF-e. Nenhum método que fale com a Focus NFe é transacional aqui: as
 * transações de banco são curtas e abertas pelos colaboradores (ver {@code IssueInvoice}), nunca em
 * volta de uma chamada HTTP. Só os métodos de leitura puramente local mantêm
 * {@code @Transactional}.
 */
@RequiredArgsConstructor
@Service
public class InvoiceService {

  private final IssueInvoice issueInvoiceService;
  private final InvoiceQuery invoiceQueryService;
  private final DanfeXmlService danfeXmlService;
  private final InvoiceCancelService invoiceCancelService;
  private final FiscalNoteXmlStorageService fiscalNoteXmlStorageService;
  private final CombinedScoreService combinedScoreService;

  public InvoiceResponse issueInvoice(Long combinedScoreId, String dadosAdicionais) {
    return issueInvoiceService.issueInvoice(combinedScoreId, dadosAdicionais);
  }

  public InvoiceResponseGet consultInvoice(String ref) {
    return invoiceQueryService.consultInvoice(ref);
  }

  public String reconcileInvoiceStatus(Long combinedScoreId) {
    return invoiceQueryService.reconcileInvoiceStatus(combinedScoreId);
  }

  public FiscalFileDownload downloadDanfe(String ref) {
    return danfeXmlService.downloadDanfe(ref);
  }

  public FiscalFileDownload downloadXml(String ref) {
    return danfeXmlService.downloadXml(ref);
  }

  public InvoiceCancelResponse cancelInvoice(String ref, String justificativa) {
    return invoiceCancelService.cancelInvoice(ref, justificativa);
  }

  /**
   * Cancela a NF-e por referência, sem exigir um CombinedScore local vinculado — usado tanto pelo
   * fluxo normal quanto pelo cancelamento manual/avulso (com suporte a cancelamento extemporâneo).
   */
  public InvoiceCancelResponse cancelInvoice(
      String ref, String justificativa, boolean extemporaneo) {
    return invoiceCancelService.cancelInvoice(ref, justificativa, extemporaneo);
  }

  public List<FiscalNoteXmlStorageResponse> findFiscalNoteXmlsByPeriod(
      LocalDate startDate, LocalDate endDate) {
    return fiscalNoteXmlStorageService.findByPeriod(startDate, endDate);
  }

  public byte[] getStoredXmlContent(String ref) {
    return fiscalNoteXmlStorageService.getXmlContent(ref);
  }

  @Transactional(readOnly = true)
  public List<OpenInvoiceResponse> listOpenInvoiceOnlyScores() {
    return combinedScoreService.listOpenInvoiceOnlyScores();
  }
}
