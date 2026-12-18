package com.hortifruti.sl.hortifruti.service.invoice;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hortifruti.sl.hortifruti.dto.invoice.InvoiceCancelResponse;
import com.hortifruti.sl.hortifruti.exception.invoice.InvoiceAlreadyCancelledException;
import com.hortifruti.sl.hortifruti.exception.invoice.InvoiceException;
import com.hortifruti.sl.hortifruti.integration.focus.FocusNfeApiClient;
import com.hortifruti.sl.hortifruti.integration.focus.FocusNfeFailures;
import com.hortifruti.sl.hortifruti.model.operation.ExternalOperationType;
import com.hortifruti.sl.hortifruti.model.purchase.CombinedScore;
import com.hortifruti.sl.hortifruti.service.operation.ExternalOperationService;
import com.hortifruti.sl.hortifruti.service.purchase.combinedscore.CombinedScoreService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

@Slf4j
@RequiredArgsConstructor
@Service
public class InvoiceCancelService {

  /**
   * Justificativa fixa usada em todo cancelamento de NF-e disparado pelo usuário via UI (botão "Dar
   * Baixa"/"Cancelar Nota Fiscal" e cancelamento manual/avulso). O usuário não escolhe mais o texto
   * — evita cancelamentos com justificativa mal preenchida ou curta demais para a Focus NFe.
   */
  public static final String MANUAL_CANCEL_JUSTIFICATIVA = "Cancelamento extemporâneo";

  private final ObjectMapper objectMapper = new ObjectMapper();

  private final FocusNfeApiClient focusNfeApiClient;

  private final InvoiceCancellationRecordUpdater recordUpdater;

  private final FiscalNoteCancellationPoller cancellationPoller;

  private final ExternalOperationService operations;

  private final CombinedScoreService combinedScoreService;

  public InvoiceCancelResponse cancelInvoice(String ref, String justificativa) {
    return cancelInvoice(ref, justificativa, false);
  }

  /**
   * Cancela a NF-e na Focus NFe. Quando {@code extemporaneo} é verdadeiro, a justificativa é
   * marcada como cancelamento extemporâneo (fora do prazo normal de ~24h da SEFAZ, permitido em
   * caráter excepcional mediante processo administrativo próprio — a chamada à Focus NFe é a mesma,
   * a diferença é apenas de prazo/autorização já obtida pelo operador).
   *
   * <p>Sem transação em volta da chamada HTTP: a operação é registrada ({@code NFE_CANCEL/STARTED})
   * numa transação curta antes do DELETE, e cada atualização local roda na própria transação depois
   * dele. Se o DELETE falhar por comunicação (timeout), o cancelamento pode ter acontecido na Focus
   * — a operação fica {@code UNKNOWN} e a conciliação consulta a nota em vez de assumir que nada
   * ocorreu.
   *
   * <p>A Focus NFe pode confirmar o cancelamento já na resposta síncrona do DELETE (status {@code
   * cancelado}) ou deixá-lo em processamento assíncrono (status {@code processando_cancelamento} —
   * a confirmação real, ou a rejeição pela SEFAZ, só chega depois). Só no primeiro caso os
   * registros locais são marcados como cancelados aqui; no segundo, {@link
   * FiscalNoteCancellationPoller} confirma antes de tocar no registro local — sem essa checagem, o
   * sistema reportaria "cancelado com sucesso" para uma nota que a SEFAZ pode acabar rejeitando.
   */
  public InvoiceCancelResponse cancelInvoice(
      String ref, String justificativa, boolean extemporaneo) {
    Long operationId = beginOperation(ref);
    try {
      String finalJustificativa =
          extemporaneo ? "[CANCELAMENTO EXTEMPORANEO] " + justificativa : justificativa;
      String response = focusNfeApiClient.cancelInvoice(ref, finalJustificativa);
      return handleCancelResponse(ref, response, operationId);
    } catch (DefiniteCancelFailure e) {
      throw e; // a operação já foi marcada FAILED onde a recusa foi detectada
    } catch (InvoiceAlreadyCancelledException e) {
      return handleAlreadyProcessed(ref, operationId, e);
    } catch (Exception e) {
      boolean definitelyNotCancelled = isDefinitiveRejection(e);
      if (definitelyNotCancelled) {
        safely(() -> operations.markFailed(operationId, e.getMessage()), operationId);
        throw new InvoiceException("Erro ao cancelar a NF-e: " + e.getMessage(), e);
      }
      safely(() -> operations.markUnknown(operationId, e.getMessage()), operationId);
      throw new InvoiceException(
          "Erro ao cancelar a NF-e: "
              + e.getMessage()
              + ". O resultado na Focus NFe é incerto — o sistema consultará a nota"
              + " automaticamente; confira o status antes de tentar novamente.",
          e);
    }
  }

  /** Recusa DEFINITIVA do cancelamento já registrada na operação (não é desfecho incerto). */
  private static final class DefiniteCancelFailure extends InvoiceException {
    DefiniteCancelFailure(String message) {
      super(message);
    }
  }

  /**
   * A Focus respondeu 422 {@code already_processed} ao DELETE. A documentação pública da Focus
   * lista esse código só para o POST de emissão ("a nota já foi autorizada") e NÃO o documenta para
   * o cancelamento — por isso a leitura "já estava cancelada" não é aceita às cegas: confirma-se o
   * status real da nota. Só {@code cancelado} aplica o efeito local; qualquer outro status é recusa
   * definitiva; se a confirmação falhar, o desfecho é incerto (conciliação decide).
   */
  private InvoiceCancelResponse handleAlreadyProcessed(
      String ref, Long operationId, InvoiceAlreadyCancelledException e) {
    String status;
    try {
      status = extractStatus(focusNfeApiClient.sendGetRequest(ref, 0));
    } catch (Exception lookupError) {
      safely(() -> operations.markUnknown(operationId, e.getMessage()), operationId);
      throw new InvoiceException(
          "A Focus NFe respondeu que a nota já foi processada, mas não foi possível confirmar se"
              + " está cancelada ("
              + lookupError.getMessage()
              + "). O sistema consultará a nota automaticamente; confira o status antes de tentar"
              + " novamente.",
          lookupError);
    }
    if (status != null && status.toLowerCase().contains("cancelado")) {
      log.info(e.getMessage());
      finishCancellation(ref, operationId);
      return new InvoiceCancelResponse(ref, "CANCELADO", e.getMessage());
    }
    String message =
        "A Focus NFe recusou o cancelamento: a nota não está cancelada (status: " + status + ").";
    safely(() -> operations.markFailed(operationId, message), operationId);
    throw new DefiniteCancelFailure(message);
  }

  /** Rejeição explícita da Focus (4xx) ou erro de validação local, antes de qualquer HTTP. */
  private boolean isDefinitiveRejection(Throwable error) {
    for (Throwable cause = error; cause != null; cause = cause.getCause()) {
      if (FocusNfeFailures.isClientRejection(cause) || cause instanceof IllegalArgumentException) {
        return true;
      }
      if (cause.getCause() == cause) {
        break;
      }
    }
    return false;
  }

  private Long beginOperation(String ref) {
    Long combinedScoreId = null;
    try {
      combinedScoreId =
          combinedScoreService.findByInvoiceRef(ref).map(CombinedScore::getId).orElse(null);
    } catch (Exception e) {
      log.warn(
          "Não foi possível localizar o agrupamento da NF-e {} para registrar o cancelamento",
          ref,
          e);
    }
    return operations.begin(ExternalOperationType.NFE_CANCEL, combinedScoreId, ref).getId();
  }

  /** Cancelamento confirmado: atualiza o local e fecha a operação (ou deixa para a conciliação). */
  private void finishCancellation(String ref, Long operationId) {
    boolean applied = recordUpdater.updateLocalRecordsBestEffort(ref);
    if (applied) {
      safely(() -> operations.markSucceeded(operationId), operationId);
    } else {
      safely(
          () ->
              operations.markExternalConfirmed(
                  operationId, "Cancelada na Focus NFe; atualização local incompleta"),
          operationId);
    }
  }

  private void safely(Runnable action, Long operationId) {
    try {
      action.run();
    } catch (Exception e) {
      log.error("Falha ao atualizar a operação externa {}: {}", operationId, e.getMessage(), e);
    }
  }

  private InvoiceCancelResponse handleCancelResponse(
      String ref, String rawResponse, Long operationId) {
    String status = extractStatus(rawResponse);

    // A documentação da Focus enumera, para o DELETE, só "cancelado" e "erro_cancelamento": este
    // último é recusa definitiva (a nota segue autorizada), não "processando".
    if (status != null && status.toLowerCase().contains("erro")) {
      String message =
          "A Focus NFe/Sefaz recusou o cancelamento (status: "
              + status
              + ")"
              + extractSefazMessage(rawResponse);
      safely(() -> operations.markFailed(operationId, message), operationId);
      throw new DefiniteCancelFailure(message);
    }

    if (isConfirmedCancelled(status)) {
      finishCancellation(ref, operationId);
      return new InvoiceCancelResponse(ref, "CANCELADO", "Nota fiscal cancelada com sucesso.");
    }

    try {
      cancellationPoller.triggerConfirmationAfterCancel(ref);
    } catch (Exception pollerError) {
      // A Focus já aceitou o pedido; sem o poller (ex.: executor saturado) a operação continua
      // aberta (STARTED) e a conciliação periódica confirma o desfecho.
      log.warn(
          "Não foi possível agendar a confirmação assíncrona do cancelamento da ref={}; a"
              + " conciliação periódica assumirá: {}",
          ref,
          pollerError.getMessage());
    }
    return new InvoiceCancelResponse(
        ref,
        "PROCESSANDO",
        "Cancelamento enviado à SEFAZ e está em processamento (status: "
            + status
            + "). A confirmação pode levar alguns minutos.");
  }

  /**
   * Sem {@code status} no corpo (formato inesperado da Focus NFe) mantém o comportamento anterior —
   * assume cancelamento confirmado — em vez de travar o fluxo por um detalhe de parsing.
   */
  private boolean isConfirmedCancelled(String status) {
    if (status == null || status.isBlank()) {
      return true;
    }
    return status.toLowerCase().contains("cancelado");
  }

  private String extractSefazMessage(String rawResponse) {
    try {
      String message = objectMapper.readTree(rawResponse).path("mensagem_sefaz").asText(null);
      return message == null || message.isBlank() ? "" : ": " + message;
    } catch (Exception e) {
      return "";
    }
  }

  private String extractStatus(String rawResponse) {
    try {
      JsonNode node = objectMapper.readTree(rawResponse);
      return node.path("status").asText(null);
    } catch (Exception e) {
      return null;
    }
  }
}
