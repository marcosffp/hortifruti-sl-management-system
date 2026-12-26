package com.hortifruti.sl.hortifruti.controller.billet;

import com.hortifruti.sl.hortifruti.dto.billet.BilletResponse;
import com.hortifruti.sl.hortifruti.dto.billet.OpenBilletResponse;
import com.hortifruti.sl.hortifruti.service.billet.BilletCancelResult;
import com.hortifruti.sl.hortifruti.service.billet.BilletPdf;
import com.hortifruti.sl.hortifruti.service.billet.BilletService;
import java.io.IOException;
import java.time.LocalDate;
import java.util.List;
import lombok.AllArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/billet")
@AllArgsConstructor
public class BilletController {

  private final BilletService billetService;

  /**
   * EMITE um boleto no Sicoob (efeito colateral real: registra a operação, chama o provedor e
   * persiste o boleto), por isso é {@code POST}. Um {@code GET} aqui podia ser disparado por
   * prefetch, cache, repetição automática de proxy ou crawler. Não há mais rota {@code GET}: uma
   * chamada antiga recebe 405 e nada é emitido.
   *
   * <p>Repetir o POST não duplica o boleto: o agrupamento só tem uma emissão válida (validação em
   * {@code BilletService#prepareBillet}) e uma emissão de desfecho incerto bloqueia novas até a
   * conciliação — ver {@code BilletService#generateBillet}.
   *
   * @param combinedScoreId ID do CombinedScore
   * @param number Número identificador do boleto (query)
   * @param dueDate Data de vencimento opcional (query, formato yyyy-MM-dd) — se null, usa a data
   *     padrão do CombinedScore
   */
  @PostMapping("/generate/{combinedScoreId}")
  public ResponseEntity<byte[]> generateBillet(
      @PathVariable Long combinedScoreId,
      @RequestParam String number,
      @RequestParam(required = false) String dueDate)
      throws IOException {
    return pdfResponse(billetService.generateBillet(combinedScoreId, number, dueDate));
  }

  /**
   * Lista boletos de um pagador específico. Sem filtros, retorna os boletos em aberto.
   *
   * @param codigoSituacao Situação do boleto (1=Em aberto, 2=Baixado, 3=Liquidado), opcional.
   */
  @GetMapping("/client/{clientId}")
  public ResponseEntity<List<BilletResponse>> listBilletByPayer(
      @PathVariable long clientId,
      @RequestParam(required = false) Integer codigoSituacao,
      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
          LocalDate dataInicio,
      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
          LocalDate dataFim)
      throws IOException {
    boolean hasFilters = codigoSituacao != null || dataInicio != null || dataFim != null;
    List<BilletResponse> billets =
        hasFilters
            ? billetService.listBilletByPayer(clientId, codigoSituacao, dataInicio, dataFim)
            : billetService.listBilletByPayer(clientId);
    return ResponseEntity.ok(billets);
  }

  /** Lista todos os boletos em aberto de todos os clientes, ordenados por data de vencimento. */
  @GetMapping("/open")
  public ResponseEntity<List<OpenBilletResponse>> listAllOpenBillets() {
    return ResponseEntity.ok(billetService.listAllOpenBillets());
  }

  @GetMapping("/issue-copy/{combinedScoreId}")
  public ResponseEntity<byte[]> issueCopy(@PathVariable Long combinedScoreId) throws IOException {
    return pdfResponse(billetService.issueCopy(combinedScoreId));
  }

  /**
   * Baixa o PDF do boleto exatamente como foi gerado e guardado no bucket (R2), sem emitir uma via
   * nova no Sicoob.
   */
  @GetMapping("/{combinedScoreId}/file")
  public ResponseEntity<byte[]> downloadStoredBillet(@PathVariable Long combinedScoreId) {
    return pdfResponse(billetService.getStoredBilletFile(combinedScoreId));
  }

  @PostMapping("/cancel/{combinedScoreId}")
  public ResponseEntity<String> cancelBillet(@PathVariable Long combinedScoreId)
      throws IOException {
    BilletCancelResult response = billetService.cancelBillet(combinedScoreId);
    return cancelResult(response);
  }

  /**
   * Só afirma "cancelado com sucesso" quando a baixa foi aceita. Em conflito (boleto em
   * baixa/liquidação) devolve a mensagem real do serviço — antes o texto de sucesso acompanhava o
   * status de erro (AUD-015). Os status HTTP são os de sempre: 200 (aceita com corpo), 204
   * (baixado) e 409 (conflito).
   */
  private ResponseEntity<String> cancelResult(BilletCancelResult result) {
    HttpStatus status =
        switch (result.outcome()) {
          case BAIXA_ACEITA_COM_CORPO -> HttpStatus.OK;
          case BAIXADO -> HttpStatus.NO_CONTENT;
          case EM_PROCESSO_DE_BAIXA_OU_LIQUIDACAO -> HttpStatus.CONFLICT;
        };
    String body = result.baixado() ? "Boleto cancelado com sucesso" : result.message();
    return ResponseEntity.status(status).body(body);
  }

  /** PDF como resposta HTTP: {@code application/pdf} e, se houver nome, anexo para download. */
  private static ResponseEntity<byte[]> pdfResponse(BilletPdf pdf) {
    HttpHeaders headers = new HttpHeaders();
    headers.setContentType(MediaType.APPLICATION_PDF);
    if (pdf.fileName() != null) {
      headers.setContentDispositionFormData("attachment", pdf.fileName());
    }
    return ResponseEntity.ok().headers(headers).body(pdf.content());
  }

  /**
   * Realiza a baixa (cancelamento) manual de um boleto direto pelo "nosso número" informado, sem
   * exigir um agrupamento (CombinedScore) local conhecido. Útil para boletos avulsos/legados cuja
   * referência local não existe ou foi perdida.
   */
  @PostMapping("/cancel-by-number")
  public ResponseEntity<String> cancelBilletByNumber(@RequestParam String nossoNumero) {
    BilletCancelResult response = billetService.cancelBilletByNumber(nossoNumero);
    return cancelResult(response);
  }

  @GetMapping("/{combinedScoreId}")
  public ResponseEntity<BilletResponse> getBilletCombinedScore(@PathVariable long combinedScoreId)
      throws IOException {
    return ResponseEntity.ok(billetService.getBilletByCombinedScore(combinedScoreId));
  }

  /**
   * Marca manualmente como pago um agrupamento com boleto (ex: pagamento recebido fora do Sicoob),
   * removendo-o da lista de boletos em aberto.
   */
  @PatchMapping("/mark-paid/{combinedScoreId}")
  public ResponseEntity<String> markBilletAsPaid(@PathVariable Long combinedScoreId) {
    billetService.markBilletAsPaid(combinedScoreId);
    return ResponseEntity.ok("Pagamento confirmado com sucesso.");
  }
}
