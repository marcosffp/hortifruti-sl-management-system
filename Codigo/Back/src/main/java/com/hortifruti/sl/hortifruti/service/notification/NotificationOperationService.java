package com.hortifruti.sl.hortifruti.service.notification;

import com.hortifruti.sl.hortifruti.dto.notification.ClientDocumentsRequest;
import com.hortifruti.sl.hortifruti.dto.notification.GenericFilesAccountingRequest;
import com.hortifruti.sl.hortifruti.dto.notification.NotificationResponse;
import com.hortifruti.sl.hortifruti.exception.notification.NotificationException;
import com.hortifruti.sl.hortifruti.exception.notification.NotificationOutcomeUnknownException;
import com.hortifruti.sl.hortifruti.model.AuthenticatedUser;
import com.hortifruti.sl.hortifruti.model.operation.IdempotentOperationType;
import com.hortifruti.sl.hortifruti.service.operation.IdempotentOperationService;
import com.hortifruti.sl.hortifruti.service.operation.IdempotentOperationService.Claim;
import com.hortifruti.sl.hortifruti.util.Fingerprint;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Envio de notificações com idempotência. NÃO é {@code @Transactional}: o envio ao provedor
 * acontece FORA de qualquer transação (T1 = claim, envio, T2 = resultado), como exige a regra
 * ARCH-12.
 *
 * <p>Sem {@code Idempotency-Key} o comportamento é o legado (envia direto, sem registro). Com a
 * chave: a MESMA (chave, destinatário) nunca é enviada duas vezes pelo sistema; repetição devolve o
 * resultado registrado, e um resultado {@code UNKNOWN} nunca é reenviado.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class NotificationOperationService {

  private static final String UNKNOWN_MESSAGE =
      "Não foi possível confirmar o envio. A mensagem pode ter sido entregue: verifique com o "
          + "destinatário antes de enviar novamente.";

  private final NotificationService notificationService;
  private final IdempotentOperationService operations;

  @org.springframework.beans.factory.annotation.Qualifier("integrationObjectMapper")
  private final ObjectMapper objectMapper;

  public NotificationResponse sendToClient(
      List<MultipartFile> files,
      ClientDocumentsRequest request,
      String idempotencyKey,
      AuthenticatedUser user) {
    if (idempotencyKey == null || idempotencyKey.isBlank()) {
      return notificationService.sendDocumentsToClient(files, request);
    }
    String hash =
        Fingerprint.of(
            "client",
            request.clientId(),
            request.channel(),
            request.customMessage() == null ? "" : request.customMessage(),
            filesFingerprint(files));
    return run(
        idempotencyKey,
        IdempotentOperationType.NOTIFICATION_CLIENT,
        user,
        "client:" + request.clientId(),
        hash,
        () -> notificationService.sendDocumentsToClient(files, request));
  }

  public NotificationResponse sendToAccounting(
      List<MultipartFile> files,
      GenericFilesAccountingRequest request,
      String idempotencyKey,
      AuthenticatedUser user) {
    if (idempotencyKey == null || idempotencyKey.isBlank()) {
      return notificationService.sendGenericFilesToAccounting(files, request);
    }
    String hash =
        Fingerprint.of(
            "accounting",
            request.cardValue(),
            request.cashValue(),
            request.customMessage() == null ? "" : request.customMessage(),
            request.to(),
            request.cc(),
            request.bcc(),
            request.individual(),
            filesFingerprint(files));
    return run(
        idempotencyKey,
        IdempotentOperationType.NOTIFICATION_ACCOUNTING,
        user,
        "accounting",
        hash,
        () -> notificationService.sendGenericFilesToAccounting(files, request));
  }

  private NotificationResponse run(
      String key,
      IdempotentOperationType type,
      AuthenticatedUser user,
      String ref,
      String hash,
      Supplier<NotificationResponse> send) {
    Claim claim = operations.claim(key, type, user, ref, hash);
    return switch (claim.outcome()) {
      case EXECUTE -> execute(key, claim.itemId(), send);
      case IN_PROGRESS ->
          new NotificationResponse(
                  false,
                  "O envio original ainda está em processamento. Consulte o status da operação.",
                  "N/A",
                  "N/A")
              .withOperation(key, "PROCESSING");
      case CANCELLED ->
          new NotificationResponse(false, claim.message(), "N/A", "N/A")
              .withOperation(key, "CANCELLED");
      case REPLAY -> replay(key, claim);
    };
  }

  private NotificationResponse execute(
      String key, Long itemId, Supplier<NotificationResponse> send) {
    try {
      NotificationResponse response = send.get();
      String detail = detailOf(response);
      if (response.success()) {
        operations.succeed(itemId, response.message(), detail);
        return response.withOperation(key, "SUCCEEDED");
      }
      // O provedor RESPONDEU que não enviou (em BOTH, um canal pode ter saído: fica em `detail`).
      operations.fail(itemId, response.message(), detail);
      return response.withOperation(key, "FAILED");
    } catch (NotificationOutcomeUnknownException e) {
      log.warn("Envio {} sem confirmação: {}", key, e.getMessage());
      return unknown(key, itemId, e.getMessage());
    } catch (NotificationException e) {
      // Recusa/validação ANTES de qualquer envio (cliente sem e-mail, ambiente bloqueado,
      // autorização do Gmail...): falha confirmada. O erro HTTP original é preservado.
      operations.fail(itemId, e.getMessage(), null);
      throw e;
    } catch (RuntimeException e) {
      // Falha inesperada: não dá para afirmar que nada saiu.
      log.error("Falha inesperada no envio {}; resultado registrado como desconhecido", key, e);
      return unknown(key, itemId, "Falha inesperada ao processar o envio.");
    }
  }

  private NotificationResponse unknown(String key, Long itemId, String reason) {
    operations.unknown(itemId, reason, null);
    return new NotificationResponse(false, UNKNOWN_MESSAGE, "UNKNOWN", "UNKNOWN")
        .withOperation(key, "UNKNOWN");
  }

  private NotificationResponse replay(String key, Claim claim) {
    JsonNode detail = parse(claim.detailJson());
    String email = text(detail, "emailStatus");
    String whatsapp = text(detail, "whatsappStatus");
    return switch (claim.status()) {
      case SUCCEEDED ->
          new NotificationResponse(true, claim.message(), email, whatsapp)
              .withOperation(key, "SUCCEEDED");
      case FAILED ->
          new NotificationResponse(false, claim.message(), email, whatsapp)
              .withOperation(key, "FAILED");
      default ->
          new NotificationResponse(false, UNKNOWN_MESSAGE, "UNKNOWN", "UNKNOWN")
              .withOperation(key, "UNKNOWN");
    };
  }

  private String detailOf(NotificationResponse response) {
    ObjectNode node = objectMapper.createObjectNode();
    node.put("emailStatus", response.emailStatus());
    node.put("whatsappStatus", response.whatsappStatus());
    return node.toString();
  }

  private JsonNode parse(String json) {
    try {
      return json == null ? null : objectMapper.readTree(json);
    } catch (Exception e) {
      return null;
    }
  }

  private static String text(JsonNode node, String field) {
    return node != null && node.hasNonNull(field) ? node.get(field).asText() : "N/A";
  }

  /** Nome, tamanho e SHA-256 de cada anexo: arquivos diferentes = payload diferente. */
  private static String filesFingerprint(List<MultipartFile> files) {
    if (files == null) {
      return "";
    }
    List<String> parts = new ArrayList<>();
    for (MultipartFile file : files) {
      try {
        parts.add(
            file.getOriginalFilename()
                + ":"
                + file.getSize()
                + ":"
                + Fingerprint.ofBytes(file.getBytes()));
      } catch (IOException e) {
        throw new NotificationException("Erro ao processar arquivos: " + e.getMessage());
      }
    }
    return String.join("|", parts);
  }
}
