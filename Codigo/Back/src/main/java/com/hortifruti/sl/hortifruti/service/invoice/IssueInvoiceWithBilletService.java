package com.hortifruti.sl.hortifruti.service.invoice;

import com.hortifruti.sl.hortifruti.config.AsyncExecutorConfig;
import com.hortifruti.sl.hortifruti.dto.invoice.InvoiceCancelResponse;
import com.hortifruti.sl.hortifruti.dto.invoice.InvoiceResponse;
import com.hortifruti.sl.hortifruti.dto.invoice.InvoiceResponseGet;
import com.hortifruti.sl.hortifruti.dto.invoice.InvoiceWithBilletResponse;
import com.hortifruti.sl.hortifruti.exception.invoice.InvoiceException;
import com.hortifruti.sl.hortifruti.exception.purchase.BilletMayExistException;
import com.hortifruti.sl.hortifruti.service.billet.BilletService;
import com.hortifruti.sl.hortifruti.service.operation.OperatorAlertService;
import com.hortifruti.sl.hortifruti.util.LogSanitizer;
import java.util.Base64;
import java.util.concurrent.CompletableFuture;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

/**
 * Orquestra a emissao de NF seguida da emissao do boleto vinculado a ela, reaproveitando {@link
 * InvoiceService} e {@link BilletService}. O numero do boleto (seuNumero) e derivado do numero
 * fiscal da NF assim que ela e autorizada. Se qualquer etapa apos a emissao da NF falhar (timeout
 * aguardando autorizacao, falha ao baixar DANFE/XML, ou falha ao emitir o boleto), a NF ja emitida
 * e cancelada automaticamente (rollback) para nao deixar uma NF orfa sem boleto vinculado.
 */
@Service
@Slf4j
public class IssueInvoiceWithBilletService {

  private final InvoiceService invoiceService;
  private final BilletService billetService;
  private final PollingPause pollingPause;

  /**
   * Política de compensação (decisão H-03). {@code true} (padrão): se o boleto pode existir no
   * Sicoob — emitido sem registro local, ou resultado incerto — a NF NÃO é cancelada, porque
   * cancelar a nota deixaria um boleto ativo cobrando por uma NF inexistente (irreversível do lado
   * do banco). {@code false} restaura o comportamento anterior (sempre cancela a NF). Quando o
   * Sicoob comprovadamente recusou ou nada foi emitido, a NF continua sendo cancelada.
   */
  private final boolean keepInvoiceWhenBilletUncertain;

  private final OperatorAlertService operatorAlerts;

  public IssueInvoiceWithBilletService(
      InvoiceService invoiceService,
      BilletService billetService,
      PollingPause pollingPause,
      @Value("${invoice-billet.compensation.keep-invoice-when-billet-uncertain:true}")
          boolean keepInvoiceWhenBilletUncertain,
      OperatorAlertService operatorAlerts) {
    this.invoiceService = invoiceService;
    this.billetService = billetService;
    this.pollingPause = pollingPause;
    this.keepInvoiceWhenBilletUncertain = keepInvoiceWhenBilletUncertain;
    this.operatorAlerts = operatorAlerts;
  }

  private static final int MAX_NUMBER_POLL_ATTEMPTS = 12;
  private static final long NUMBER_POLL_INTERVAL_MS = 10_000;

  /**
   * Wrapper {@code @Async} de {@link #issueInvoiceAndBillet} — {@link #waitForInvoiceNumber} pode
   * bloquear por até ~2min em {@code Thread.sleep}, e sem isso essa espera prendia uma thread do
   * servlet (pool limitado do Tomcat) por todo esse tempo. Rodar num executor dedicado libera a
   * thread do servlet para atender outras requisições enquanto esta aguarda; o controller usa
   * {@code CompletableFuture} como tipo de retorno para o Spring MVC manter a requisição HTTP
   * original aberta sem bloquear nada (ver {@code spring.mvc.async.request-timeout}).
   */
  @Async(AsyncExecutorConfig.INVOICE_BILLET)
  public CompletableFuture<InvoiceWithBilletResponse> issueInvoiceAndBilletAsync(
      Long combinedScoreId, String dadosAdicionais, String dueDate) {
    try {
      return CompletableFuture.completedFuture(
          issueInvoiceAndBillet(combinedScoreId, dadosAdicionais, dueDate));
    } catch (RuntimeException e) {
      return CompletableFuture.failedFuture(e);
    }
  }

  public InvoiceWithBilletResponse issueInvoiceAndBillet(
      Long combinedScoreId, String dadosAdicionais, String dueDate) {
    InvoiceResponse invoiceResponse = invoiceService.issueInvoice(combinedScoreId, dadosAdicionais);
    String ref = invoiceResponse.ref();

    try {
      InvoiceResponseGet invoiceInfo = waitForInvoiceNumber(ref);
      String billetNumber = invoiceInfo.number();

      byte[] danfeBytes = extractBytes(invoiceService.downloadDanfe(ref));
      byte[] xmlBytes = extractBytes(invoiceService.downloadXml(ref));

      byte[] billetBytes =
          billetService.generateBillet(combinedScoreId, billetNumber, dueDate).content();
      if (billetBytes == null || billetBytes.length == 0) {
        throw new InvoiceException("Boleto gerado sem conteúdo.");
      }

      return new InvoiceWithBilletResponse(
          ref,
          invoiceInfo.number(),
          billetNumber,
          Base64.getEncoder().encodeToString(danfeBytes),
          Base64.getEncoder().encodeToString(xmlBytes),
          Base64.getEncoder().encodeToString(billetBytes));
    } catch (BilletMayExistException e) {
      if (!keepInvoiceWhenBilletUncertain) {
        throw compensate(combinedScoreId, ref, e);
      }
      log.error(
          "Fluxo combinado NF + Boleto: o boleto PODE existir no Sicoob (combinedScoreId={},"
              + " invoiceRef={}) — a NF foi MANTIDA; a conciliação decidirá",
          LogSanitizer.safe(combinedScoreId),
          LogSanitizer.safe(ref),
          e);
      operatorAlerts.invoiceKeptWithoutBillet(combinedScoreId, ref, e.getMessage());
      throw new InvoiceException(
          "A nota fiscal (ref "
              + ref
              + ") foi emitida e foi MANTIDA: o boleto pode ter sido emitido no Sicoob, mas o"
              + " resultado é incerto ou ainda não foi registrado. O sistema concilia"
              + " automaticamente — NÃO emita outra nota nem outro boleto para este agrupamento."
              + " Se depois da conciliação o boleto não existir, gere-o pela aba 'NF sem Boleto'."
              + " Detalhes: "
              + e.getMessage(),
          e);
    } catch (Exception e) {
      throw compensate(combinedScoreId, ref, e);
    }
  }

  /** Compensação: cancela a NF e monta a exceção com o resultado REAL do cancelamento. */
  private InvoiceException compensate(Long combinedScoreId, String ref, Exception e) {
    log.error(
        "Erro no fluxo combinado NF + Boleto para combinedScoreId={}, invoiceRef={} — cancelando a"
            + " NF automaticamente (rollback)",
        LogSanitizer.safe(combinedScoreId),
        LogSanitizer.safe(ref),
        e);
    String rollbackResult = rollbackInvoice(ref);
    return new InvoiceException(
        "Erro ao gerar NF e boleto vinculado. " + rollbackResult + " Detalhes: " + e.getMessage(),
        e);
  }

  /**
   * Tenta cancelar a NF e descreve o resultado REAL ao usuário. Antes, a mensagem afirmava
   * "cancelada automaticamente" mesmo quando o cancelamento falhava ou ainda estava em
   * processamento na Sefaz.
   */
  private String rollbackInvoice(String ref) {
    try {
      InvoiceCancelResponse cancel =
          invoiceService.cancelInvoice(
              ref, "Rollback automático: falha ao gerar o boleto vinculado à nota fiscal");
      if ("CANCELADO".equals(cancel.status())) {
        return "A nota fiscal emitida foi cancelada automaticamente.";
      }
      log.warn(
          "Rollback da NF ref={} ainda não confirmado pela Sefaz (status={})",
          ref,
          cancel.status());
      return "O cancelamento automático da nota fiscal (ref "
          + ref
          + ") foi enviado à Sefaz e ainda está em processamento — confirme o resultado antes de"
          + " emitir uma nova nota.";
    } catch (Exception cancelException) {
      log.error(
          "Falha ao executar o rollback (cancelamento) da NF ref={} — requer verificação manual",
          ref,
          cancelException);
      return "ATENÇÃO: a nota fiscal (ref "
          + ref
          + ") foi emitida e NÃO foi possível cancelá-la automaticamente ("
          + cancelException.getMessage()
          + "). Cancele-a manualmente.";
    }
  }

  private InvoiceResponseGet waitForInvoiceNumber(String ref) {
    InvoiceException lastError = null;

    for (int attempt = 1; attempt <= MAX_NUMBER_POLL_ATTEMPTS; attempt++) {
      sleep(NUMBER_POLL_INTERVAL_MS);
      try {
        InvoiceResponseGet info = invoiceService.consultInvoice(ref);
        if (info.number() != null && !info.number().isBlank()) {
          return info;
        }
      } catch (InvoiceException e) {
        lastError = e;
      }
    }

    throw new InvoiceException(
        "O número da nota fiscal não ficou disponível a tempo para gerar o boleto vinculado.",
        lastError);
  }

  private void sleep(long milliseconds) {
    try {
      pollingPause.pause(milliseconds);
    } catch (InterruptedException ie) {
      Thread.currentThread().interrupt();
      throw new InvoiceException("Interrompido ao aguardar autorização da nota fiscal", ie);
    }
  }

  private byte[] extractBytes(FiscalFileDownload file) {
    if (file.content() == null) {
      throw new InvoiceException("Arquivo da nota fiscal veio vazio.");
    }
    return file.content();
  }
}
