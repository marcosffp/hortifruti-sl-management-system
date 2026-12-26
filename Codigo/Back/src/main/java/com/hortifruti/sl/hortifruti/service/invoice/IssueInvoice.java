package com.hortifruti.sl.hortifruti.service.invoice;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hortifruti.sl.hortifruti.dto.invoice.InvoiceResponse;
import com.hortifruti.sl.hortifruti.dto.invoice.IssueInvoiceRequest;
import com.hortifruti.sl.hortifruti.dto.invoice.ItemRequest;
import com.hortifruti.sl.hortifruti.dto.invoice.RecipientRequest;
import com.hortifruti.sl.hortifruti.exception.invoice.InvoiceException;
import com.hortifruti.sl.hortifruti.integration.focus.FocusNfeApiClient;
import com.hortifruti.sl.hortifruti.integration.focus.FocusNfeFailures;
import com.hortifruti.sl.hortifruti.model.operation.ExternalOperation;
import com.hortifruti.sl.hortifruti.model.operation.ExternalOperationType;
import com.hortifruti.sl.hortifruti.model.purchase.Client;
import com.hortifruti.sl.hortifruti.model.purchase.CombinedScore;
import com.hortifruti.sl.hortifruti.service.invoice.factory.InvoiceItem;
import com.hortifruti.sl.hortifruti.service.invoice.factory.InvoicePayload;
import com.hortifruti.sl.hortifruti.service.invoice.factory.Recipient;
import com.hortifruti.sl.hortifruti.service.operation.ExternalOperationService;
import com.hortifruti.sl.hortifruti.service.purchase.client.ClientBusinessRules;
import com.hortifruti.sl.hortifruti.service.purchase.client.ClientService;
import com.hortifruti.sl.hortifruti.service.purchase.combinedscore.CombinedScoreService;
import com.hortifruti.sl.hortifruti.util.LogSanitizer;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

@Slf4j
@RequiredArgsConstructor
@Service
public class IssueInvoice {

  private final ObjectMapper objectMapper = new ObjectMapper();

  private static final int COMPLETE = 1;

  private final String NATUREZA_OPERACAO = "Venda de Produtos Hortifrutigranjeiros";

  private final ClientService clientService;
  private final CombinedScoreService combinedScoreService;
  private final Recipient recipientService;
  private final InvoiceItem invoiceItemService;
  private final InvoicePayload invoicePayloadService;
  private final String info = "Venda de produtos hortifrutigranjeiros frescos";
  private final FocusNfeApiClient focusNfeApiClient;
  private final FiscalNoteXmlStorageService fiscalNoteXmlStorageService;
  private final ExternalOperationService operations;
  private final TransactionTemplate transactionTemplate;

  /**
   * Emissão de NF-e em três momentos — a chamada HTTP à Focus NFe NÃO roda dentro de transação:
   *
   * <ol>
   *   <li><b>T1 (curta):</b> trava o agrupamento (FOR UPDATE), checa duplicidade (NF já emitida ou
   *       emissão em andamento), monta o payload e registra a operação ({@code NFE_ISSUE/STARTED})
   *       com a {@code ref} que será enviada. Commit — o lock é liberado antes do HTTP.
   *   <li><b>HTTP:</b> POST na Focus NFe. Em qualquer falha, consulta a Focus pela mesma {@code
   *       ref} antes de concluir que a emissão não aconteceu.
   *   <li><b>T2 (curta):</b> trava de novo, registra a NF no agrupamento e fecha a operação. Se T2
   *       falhar, a operação fica {@code EXTERNAL_CONFIRMED} e a reconciliação conclui depois.
   * </ol>
   *
   * Duplo clique: a 2ª requisição espera só a T1 da 1ª; ao entrar, encontra a operação aberta e é
   * rejeitada — a {@code ref} nunca se perde, mesmo que o processo caia entre T1 e T2.
   */
  public InvoiceResponse issueInvoice(Long combinedScoreId, String dadosAdicionais) {
    PreparedIssuance prepared =
        transactionTemplate.execute(status -> prepareIssuance(combinedScoreId, dadosAdicionais));
    String ref = prepared.ref();
    Long operationId = prepared.operationId();

    InvoiceResponse invoiceResponse;
    JsonNode responseNode;
    try {
      String response = focusNfeApiClient.sendRequest(ref, prepared.payload());
      responseNode = objectMapper.readTree(response);
      invoiceResponse = objectMapper.treeToValue(responseNode, InvoiceResponse.class);
    } catch (Exception issueError) {
      // Não sabemos se a Focus NFe processou o POST antes da falha (ex: timeout esperando a
      // resposta; o próprio cliente HTTP reenvia o POST uma vez em erro de rede) — como a ref é
      // gerada por nós e já está persistida, sempre podemos consultá-la: se a Focus NFe a
      // reconhece, a emissão de fato aconteceu e só a resposta se perdeu. Nunca repetimos o POST.
      Reconciliation reconciliation = reconcileAfterIssueFailure(ref, issueError);
      if (reconciliation.confirmed() == null) {
        closeOperationAfterUnconfirmedFailure(operationId, reconciliation, issueError);
        throw new InvoiceException(
            "Erro ao emitir nota fiscal: "
                + issueError.getMessage()
                + (reconciliation.definitelyNotIssued()
                    ? ""
                    : ". O resultado na Focus NFe é incerto: uma nova emissão para este agrupamento"
                        + " ficará bloqueada até a conciliação automática confirmar o desfecho."),
            issueError);
      }
      invoiceResponse = reconciliation.confirmed().response();
      responseNode = reconciliation.confirmed().node();
    }

    // A Focus NFe às vezes já resolve a autorização (ou rejeição) da Sefaz na própria resposta
    // síncrona do POST, sem passar pelo "processando_autorizacao" assíncrono. Se não checarmos
    // isso aqui, marcamos hasInvoice=true para uma nota que a Sefaz já rejeitou — o agrupamento
    // fica travado mostrando "Ver NF" no front para uma NF que nunca existiu de fato.
    if (isRejectedStatus(invoiceResponse.status())) {
      String rejection = buildRejectionMessage(responseNode, invoiceResponse.status());
      safelyMark(
          operationId, () -> operations.markFailed(operationId, rejection), "rejeição da Sefaz");
      throw new InvoiceException(rejection);
    }

    // A partir daqui a Focus NFe já confirmou que aceitou a NF — qualquer falha abaixo é só no
    // registro/pós-processamento local, NÃO significa que a NF não foi emitida. Por isso essas
    // falhas não são mais reembrulhadas como "erro ao emitir nota fiscal" (o que sugeriria ao
    // usuário que é seguro tentar de novo e arriscaria duplicar a NF na Focus NFe).
    String registeredRef = invoiceResponse.ref() != null ? invoiceResponse.ref() : ref;
    try {
      registerIssuedInvoice(combinedScoreId, registeredRef, operationId);
    } catch (Exception persistError) {
      safelyMark(
          operationId,
          () ->
              operations.markExternalConfirmed(
                  operationId, "NF emitida na Focus NFe; falha ao registrar localmente"),
          "falha no registro local");
      log.error(
          "CRÍTICO: NF emitida na Focus NFe (ref={}) mas falha ao registrar localmente para"
              + " combinedScoreId={} — a conciliação automática tentará concluir o registro",
          LogSanitizer.safe(registeredRef),
          LogSanitizer.safe(combinedScoreId),
          persistError);
      throw new InvoiceException(
          "A nota fiscal FOI emitida com sucesso (ref="
              + registeredRef
              + "), mas houve uma falha ao registrar isso no sistema. NÃO gere uma nova nota"
              + " fiscal para este agrupamento — o sistema tentará concluir o registro"
              + " automaticamente; se persistir, contate o suporte informando esta referência.",
          persistError);
    }

    try {
      fiscalNoteXmlStorageService.triggerSaveAfterIssuance(registeredRef);
    } catch (Exception xmlError) {
      log.warn(
          "Falha ao disparar salvamento do XML/DANFE para ref={} — não afeta a emissão, que já"
              + " foi confirmada e registrada",
          registeredRef,
          xmlError);
    }

    return invoiceResponse;
  }

  private record PreparedIssuance(String ref, String payload, Long operationId) {}

  /** T1: tudo aqui é leitura + o registro da operação; nenhuma chamada externa. */
  private PreparedIssuance prepareIssuance(Long combinedScoreId, String dadosAdicionais) {
    // Trava a linha do agrupamento (SELECT ... FOR UPDATE) para serializar requisições
    // concorrentes: a segunda só prossegue depois que a primeira commitou a operação em andamento
    // (T1) e cai no bloqueio de duplicidade abaixo.
    CombinedScore combinedScore = combinedScoreService.findByIdForUpdate(combinedScoreId);

    if (combinedScore.isHasInvoice()) {
      throw new InvoiceException(
          "Nota fiscal já foi emitida para este agrupamento (id " + combinedScoreId + ").");
    }

    operations
        .findOpen(combinedScoreId, ExternalOperationType.NFE_ISSUE)
        .ifPresent(
            open -> {
              throw new InvoiceException(
                  "Já existe uma emissão de nota fiscal em andamento (ou aguardando conciliação)"
                      + " para este agrupamento (id "
                      + combinedScoreId
                      + ", ref "
                      + open.getExternalRef()
                      + "). Aguarde a conclusão antes de tentar novamente.");
            });

    String ref = UUID.randomUUID().toString();
    String payload;
    try {
      Client client = fetchClient(combinedScore.getClientId());

      RecipientRequest recipient = recipientService.createRecipientRequest(client.getId());

      List<ItemRequest> items =
          invoiceItemService.createItems(
              combinedScore.getGroupedProducts(), recipient.endereco().uf());

      IssueInvoiceRequest request =
          buildInvoiceRequest(recipient, items, combinedScore, dadosAdicionais);

      payload = invoicePayloadService.buildFocusNfePayload(request, ref);
    } catch (Exception buildError) {
      // Nada foi enviado nem registrado: não há o que reconciliar.
      throw new InvoiceException(
          "Erro ao emitir nota fiscal: " + buildError.getMessage(), buildError);
    }

    ExternalOperation operation =
        operations.begin(ExternalOperationType.NFE_ISSUE, combinedScoreId, ref);
    return new PreparedIssuance(ref, payload, operation.getId());
  }

  /**
   * T2 (também usada pela conciliação): registra a NF no agrupamento e fecha a operação, na mesma
   * transação. Idempotente — se o agrupamento já tem esta ref, só fecha a operação.
   */
  void registerIssuedInvoice(Long combinedScoreId, String ref, Long operationId) {
    transactionTemplate.executeWithoutResult(
        status -> {
          CombinedScore combinedScore = combinedScoreService.findByIdForUpdate(combinedScoreId);
          if (combinedScore.isHasInvoice()) {
            if (!ref.equals(combinedScore.getInvoiceRef())) {
              throw new InvoiceException(
                  "Agrupamento "
                      + combinedScoreId
                      + " já possui outra nota fiscal (ref "
                      + combinedScore.getInvoiceRef()
                      + "); a ref emitida "
                      + ref
                      + " exige conferência manual.");
            }
          } else {
            combinedScore.registrarNota(ref);
            combinedScoreService.save(combinedScore);
          }
          operations.markSucceeded(operationId);
        });
  }

  /** Resultado da consulta de conciliação à Focus NFe. */
  private record Reconciliation(ReconciliationResult confirmed, boolean definitelyNotIssued) {}

  private record ReconciliationResult(InvoiceResponse response, JsonNode node) {}

  /**
   * Consulta a Focus NFe pela ref (gerada antes do POST e já persistida) para confirmar se a
   * emissão que falhou no cliente na verdade foi processada do outro lado. Distingue três
   * desfechos: confirmada; comprovadamente inexistente (Focus respondeu 404 para a ref); ou incerto
   * (a própria consulta falhou) — só no segundo é seguro liberar nova emissão.
   */
  private Reconciliation reconcileAfterIssueFailure(String ref, Exception issueError) {
    try {
      String response = focusNfeApiClient.sendGetRequest(ref, COMPLETE);
      JsonNode node = objectMapper.readTree(response);
      InvoiceResponse reconciled = objectMapper.treeToValue(node, InvoiceResponse.class);
      if (reconciled.status() == null || reconciled.status().isBlank()) {
        return new Reconciliation(null, false);
      }
      log.warn(
          "Emissão de NF-e (ref={}) falhou no cliente ({}), mas reconciliação confirmou que a"
              + " Focus NFe já processou a requisição (status={}) — tratando como emitida para"
              + " evitar duplicidade",
          ref,
          issueError.getMessage(),
          reconciled.status());
      return new Reconciliation(new ReconciliationResult(reconciled, node), false);
    } catch (Exception reconcileError) {
      boolean notFound = FocusNfeFailures.isNotFound(reconcileError);
      log.warn(
          "Não foi possível reconciliar a ref={} após falha na emissão ({}) — reportando a falha"
              + " original: {}",
          ref,
          notFound ? "Focus NFe não conhece a ref" : "consulta também falhou",
          reconcileError.getMessage());
      return new Reconciliation(null, notFound);
    }
  }

  private void closeOperationAfterUnconfirmedFailure(
      Long operationId, Reconciliation reconciliation, Exception issueError) {
    String reason = "Falha na emissão: " + issueError.getMessage();
    if (reconciliation.definitelyNotIssued()) {
      safelyMark(operationId, () -> operations.markFailed(operationId, reason), "falha comprovada");
    } else {
      safelyMark(
          operationId, () -> operations.markUnknown(operationId, reason), "desfecho incerto");
    }
  }

  /** Atualizar a operação é auditoria/recuperação: nunca pode mascarar o erro original. */
  private void safelyMark(Long operationId, Runnable mark, String what) {
    try {
      mark.run();
    } catch (Exception e) {
      log.error(
          "Falha ao registrar na operação externa {} o desfecho '{}': {}",
          operationId,
          what,
          e.getMessage(),
          e);
    }
  }

  static boolean isRejectedStatus(String status) {
    if (status == null) {
      return false;
    }
    String normalized = status.toLowerCase();
    return normalized.contains("erro")
        || normalized.contains("denegado")
        || normalized.contains("cancelado")
        || normalized.contains("rejeitado");
  }

  private String buildRejectionMessage(JsonNode responseNode, String status) {
    String mensagemSefaz = responseNode.path("mensagem_sefaz").asText(null);
    if (mensagemSefaz != null && !mensagemSefaz.isBlank()) {
      return "A Sefaz rejeitou a nota fiscal: " + mensagemSefaz;
    }
    return "A nota fiscal não foi autorizada pela Sefaz (status: " + status + ").";
  }

  private IssueInvoiceRequest buildInvoiceRequest(
      RecipientRequest recipient,
      List<ItemRequest> items,
      CombinedScore combinedScore,
      String dadosAdicionais) {

    Client client = fetchClient(combinedScore.getClientId());
    String firstName = client.getClientName().split("\\s+")[0].toUpperCase().trim();

    ClientBusinessRules.ClientRule clientRule = ClientBusinessRules.getRuleForCnpjClient(firstName);

    String customNoteText = clientRule.buildInvoiceNoteText(dadosAdicionais);
    String infoText = customNoteText != null ? customNoteText : info;

    String dataHora =
        combinedScore
            .getConfirmedAt()
            .atTime(LocalTime.now(ZoneId.of("America/Sao_Paulo")))
            .atZone(ZoneId.of("America/Sao_Paulo"))
            .format(DateTimeFormatter.ISO_OFFSET_DATE_TIME);

    return new IssueInvoiceRequest(
        combinedScore.getId(), NATUREZA_OPERACAO, dataHora, recipient, items, infoText);
  }

  private Client fetchClient(Long clientId) {
    return clientService.findById(clientId);
  }
}
