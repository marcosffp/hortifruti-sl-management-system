package com.hortifruti.sl.hortifruti.controller.notification;

import com.hortifruti.sl.hortifruti.dto.notification.*;
import com.hortifruti.sl.hortifruti.exception.InvalidRequestException;
import com.hortifruti.sl.hortifruti.model.AuthenticatedUser;
import com.hortifruti.sl.hortifruti.model.notification.NotificationChannel;
import com.hortifruti.sl.hortifruti.service.notification.BulkNotificationService;
import com.hortifruti.sl.hortifruti.service.notification.DatabaseStorageAlertService;
import com.hortifruti.sl.hortifruti.service.notification.NotificationOperationService;
import com.hortifruti.sl.hortifruti.service.notification.NotificationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import java.math.BigDecimal;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/notifications")
@RequiredArgsConstructor
@io.swagger.v3.oas.annotations.tags.Tag(
    name = "Notificações",
    description = "API para envio de notificações e documentos via email e WhatsApp")
public class NotificationController {

  private final NotificationService notificationService;
  private final NotificationOperationService notificationOperations;
  private final BulkNotificationService bulkNotificationService;
  private final DatabaseStorageAlertService databaseStorageAlertService;

  @PreAuthorize("hasRole('MANAGER')")
  @GetMapping("/accounting/recipients")
  @Operation(
      summary = "Listar destinatários da contabilidade",
      description =
          "Retorna os emails configurados em ACCOUNTING_EMAIL para receber envios da contabilidade")
  public ResponseEntity<List<String>> getAccountingRecipients() {
    return ResponseEntity.ok(notificationService.getAccountingRecipients());
  }

  @PreAuthorize("hasRole('MANAGER')")
  @Operation(
      summary = "Enviar arquivos genéricos para contabilidade",
      description =
          "Upload de arquivos genéricos (opcional) e valores de cartão e dinheiro (opcionais). Envia apenas via email, em uma única mensagem para todos os destinatários (Para/Cc/Cco). Sem `to`, usa ACCOUNTING_EMAIL.")
  @PostMapping(value = "/accounting/generic-files", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
  public ResponseEntity<NotificationResponse> sendGenericFilesToAccounting(
      @Parameter(
              description = "Arquivos a serem enviados para contabilidade (opcional)",
              content = @Content(mediaType = MediaType.MULTIPART_FORM_DATA_VALUE))
          @RequestParam(required = false)
          List<MultipartFile> files,
      @Parameter(description = "Valor do cartão (opcional)")
          @RequestParam(required = false, defaultValue = "0")
          String cardValue,
      @Parameter(description = "Valor em dinheiro (opcional)")
          @RequestParam(required = false, defaultValue = "0")
          String cashValue,
      @Parameter(description = "Mensagem personalizada (opcional)") @RequestParam(required = false)
          String customMessage,
      @Parameter(description = "Destinatários do campo Para (opcional; padrão ACCOUNTING_EMAIL)")
          @RequestParam(required = false)
          List<String> to,
      @Parameter(description = "Destinatários em cópia visível, Cc (opcional)")
          @RequestParam(required = false)
          List<String> cc,
      @Parameter(description = "Destinatários em cópia oculta, Cco (opcional)")
          @RequestParam(required = false)
          List<String> bcc,
      @Parameter(description = "Envia uma mensagem separada para cada destinatário de `to`")
          @RequestParam(required = false, defaultValue = "false")
          boolean individual,
      @Parameter(description = "Chave de idempotência da operação (UUID gerado pelo cliente)")
          @RequestHeader(name = "Idempotency-Key", required = false)
          String idempotencyKey,
      @AuthenticationPrincipal AuthenticatedUser user) {
    GenericFilesAccountingRequest request =
        new GenericFilesAccountingRequest(
            parseMoneyParam("cardValue", cardValue),
            parseMoneyParam("cashValue", cashValue),
            customMessage,
            to,
            cc,
            bcc,
            individual);
    NotificationResponse response =
        notificationOperations.sendToAccounting(files, request, idempotencyKey, user);
    return ResponseEntity.ok(response);
  }

  @Operation(
      summary = "Enviar documentos para cliente",
      description = "Envio de documentos para cliente específico via email e/ou WhatsApp")
  @PostMapping(value = "/client/documents", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
  public ResponseEntity<NotificationResponse> sendDocumentsToClient(
      @Parameter(
              description = "Arquivos a serem enviados para o cliente (opcional)",
              content = @Content(mediaType = MediaType.MULTIPART_FORM_DATA_VALUE))
          @RequestParam(required = false)
          List<MultipartFile> files,
      @Parameter(description = "ID do cliente") @RequestParam Long clientId,
      @Parameter(description = "Canal de comunicação (EMAIL, WHATSAPP, BOTH)") @RequestParam
          String channel,
      @Parameter(description = "Mensagem personalizada (opcional)") @RequestParam(required = false)
          String customMessage,
      @Parameter(description = "Chave de idempotência da operação (UUID gerado pelo cliente)")
          @RequestHeader(name = "Idempotency-Key", required = false)
          String idempotencyKey,
      @AuthenticationPrincipal AuthenticatedUser user) {
    ClientDocumentsRequest request =
        new ClientDocumentsRequest(clientId, parseChannel(channel), customMessage);
    NotificationResponse response =
        notificationOperations.sendToClient(files, request, idempotencyKey, user);
    return ResponseEntity.ok(response);
  }

  @PreAuthorize("hasRole('MANAGER')")
  @PostMapping("/test/database-storage-alert")
  @Operation(
      summary = "Testar email de alerta de armazenamento, excluir depois",
      description = "Envia um email de teste com dados reais do banco de dados atual")
  @ApiResponses(
      value = {
        @ApiResponse(responseCode = "200", description = "Email de teste enviado com sucesso"),
        @ApiResponse(responseCode = "500", description = "Erro ao enviar email de teste"),
        @ApiResponse(responseCode = "403", description = "Acesso negado - apenas administradores")
      })
  public ResponseEntity<StorageAlertTestResponse> testDatabaseStorageAlert() {
    return ResponseEntity.ok(
        StorageAlertTestResponse.from(databaseStorageAlertService.sendTestStorageAlert()));
  }

  @PostMapping(value = "/send-bulk", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
  @Operation(
      summary = "Enviar notificações em massa",
      description = "Envia múltiplos arquivos para múltiplos clientes via e-mail e/ou WhatsApp")
  public CompletableFuture<ResponseEntity<BulkNotificationResponse>> sendBulkNotifications(
      @RequestParam List<MultipartFile> files,
      @RequestParam List<Long> clientIds,
      @RequestParam List<String> channels,
      @RequestParam String destinationType,
      @RequestParam(required = false) String customMessage) {
    return bulkNotificationService
        .sendBulkNotificationsAsync(files, clientIds, channels, destinationType, customMessage)
        .thenApply(ResponseEntity::ok);
  }

  /**
   * {@code new BigDecimal(String)} lança {@link NumberFormatException} para um valor mal formatado
   * — envolve em {@link InvalidRequestException} (400) com uma mensagem que identifica qual
   * parâmetro falhou.
   */
  private BigDecimal parseMoneyParam(String paramName, String value) {
    try {
      return new BigDecimal(value);
    } catch (NumberFormatException e) {
      throw new InvalidRequestException(
          "Valor inválido para \"" + paramName + "\": \"" + value + "\".", e);
    }
  }

  /**
   * {@code NotificationChannel.valueOf} lança {@link IllegalArgumentException} para um canal
   * desconhecido — envolve em {@link InvalidRequestException} (400) listando os valores aceitos.
   */
  private NotificationChannel parseChannel(String channel) {
    try {
      return NotificationChannel.valueOf(channel.toUpperCase());
    } catch (IllegalArgumentException e) {
      throw new InvalidRequestException(
          "Canal inválido: \"" + channel + "\". Valores aceitos: EMAIL, WHATSAPP, BOTH.", e);
    }
  }
}
