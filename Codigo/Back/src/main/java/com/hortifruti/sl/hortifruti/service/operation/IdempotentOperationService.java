package com.hortifruti.sl.hortifruti.service.operation;

import com.hortifruti.sl.hortifruti.dto.operation.OperationItemResponse;
import com.hortifruti.sl.hortifruti.dto.operation.OperationStatusResponse;
import com.hortifruti.sl.hortifruti.exception.operation.OperationException;
import com.hortifruti.sl.hortifruti.model.AuthenticatedUser;
import com.hortifruti.sl.hortifruti.model.Role;
import com.hortifruti.sl.hortifruti.model.operation.IdempotentOperation;
import com.hortifruti.sl.hortifruti.model.operation.IdempotentOperationItem;
import com.hortifruti.sl.hortifruti.model.operation.IdempotentOperationType;
import com.hortifruti.sl.hortifruti.model.operation.OperationCounts;
import com.hortifruti.sl.hortifruti.model.operation.OperationItemStatus;
import com.hortifruti.sl.hortifruti.model.operation.OperationState;
import com.hortifruti.sl.hortifruti.repository.operation.IdempotentOperationItemRepository;
import com.hortifruti.sl.hortifruti.repository.operation.IdempotentOperationRepository;
import com.hortifruti.sl.hortifruti.util.Fingerprint;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Pattern;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Idempotência e estado de operações com efeito externo (envio de notificações, importação de
 * extratos). NUNCA fala com sistema externo: cada método é uma transação curta, na mesma fronteira
 * T1 / chamada externa / T2 do {@link ExternalOperationService}.
 *
 * <p>Fluxo de quem executa: {@link #claim} (T1) → se {@code EXECUTE}, chama o provedor FORA de
 * transação → {@link #succeed}/{@link #fail}/{@link #unknown} (T2). Uma repetição com a mesma chave
 * nunca volta a {@code EXECUTE}: recebe o resultado já registrado.
 *
 * <p>Concorrência: criação de operação/itens por {@code INSERT ... ON DUPLICATE KEY} sobre chave
 * única, e cada transição por {@code UPDATE ... WHERE status = <esperado>} (compare-and-set); o
 * isolamento READ_COMMITTED garante que cada leitura enxerga o que outra requisição acabou de
 * confirmar.
 *
 * <p>Garantia: o sistema não envia DUAS vezes a mesma (chave, destinatário). O que for incerto fica
 * {@code UNKNOWN} e jamais é reenviado; os provedores não oferecem idempotência própria, então não
 * há "exatamente uma vez" fim a fim — só "no máximo uma vez, por iniciativa nossa".
 */
@Slf4j
@Service
public class IdempotentOperationService {

  private static final ZoneId BRAZIL_ZONE = ZoneId.of("America/Sao_Paulo");
  private static final Pattern VALID_KEY = Pattern.compile("[A-Za-z0-9_-]{16,64}");
  private static final int MAX_MESSAGE_LENGTH = 500;
  private static final String STALE_MESSAGE =
      "O processamento foi interrompido sem registrar o resultado (reinício ou queda do servidor). "
          + "O envio pode ter ocorrido.";
  private static final String CANCEL_MESSAGE = "Cancelado antes de ser processado.";

  private final IdempotentOperationRepository operations;
  private final IdempotentOperationItemRepository items;
  private final ObjectMapper objectMapper;

  /**
   * Quanto tempo um item pode ficar {@code PROCESSING} antes de ser considerado interrompido e
   * passar a {@code UNKNOWN}. Deve ser MAIOR que o pior caso legítimo de um envio (propriedade
   * {@code operations.processing-timeout}, padrão 15 minutos).
   */
  private volatile Duration processingTimeout;

  public IdempotentOperationService(
      IdempotentOperationRepository operations,
      IdempotentOperationItemRepository items,
      @org.springframework.beans.factory.annotation.Qualifier("integrationObjectMapper")
          ObjectMapper objectMapper,
      @Value("${operations.processing-timeout:PT15M}") Duration processingTimeout) {
    this.operations = operations;
    this.items = items;
    this.objectMapper = objectMapper;
    this.processingTimeout = processingTimeout;
  }

  public enum ClaimOutcome {
    /** Esta chamada venceu a corrida: pode (e deve) executar a operação. */
    EXECUTE,
    /** Outra requisição está executando este mesmo item. */
    IN_PROGRESS,
    /**
     * O item já tem resultado registrado (SUCCEEDED, FAILED ou UNKNOWN): devolver, não reenviar.
     */
    REPLAY,
    /** O item foi cancelado antes de ser processado. */
    CANCELLED
  }

  public record Claim(
      ClaimOutcome outcome,
      Long itemId,
      OperationItemStatus status,
      String message,
      String detailJson) {}

  /** T1: reconhece a operação (ou a cria) e tenta assumir o item. */
  @Transactional(isolation = Isolation.READ_COMMITTED)
  public Claim claim(
      String key,
      IdempotentOperationType type,
      AuthenticatedUser user,
      String recipientRef,
      String requestHash) {
    validateKey(key);
    LocalDateTime now = now();

    operations.insertIfAbsent(key, type.name(), user.getId(), user.getUsername(), null, now);
    IdempotentOperation op = loadOwned(key, type, user);
    items.insertPendingIfAbsent(op.getId(), recipientRef, now);
    recoverStale(op.getId(), now);

    IdempotentOperationItem item = loadItem(op.getId(), recipientRef);
    assertSamePayload(item, requestHash);

    if (items.claim(item.getId(), requestHash, now) == 1) {
      return new Claim(
          ClaimOutcome.EXECUTE, item.getId(), OperationItemStatus.PROCESSING, null, null);
    }

    // Perdeu a corrida (ou o cancelamento bloqueou): o estado atual do banco decide.
    IdempotentOperationItem current = loadItem(op.getId(), recipientRef);
    assertSamePayload(current, requestHash);
    OperationItemStatus status = current.getStatus();
    if (status == OperationItemStatus.PENDING) {
      // Só um cancelamento pedido impede o claim de um PENDING.
      operations
          .findById(op.getId())
          .filter(IdempotentOperation::isCancelRequested)
          .ifPresent(o -> items.cancelPendingItem(current.getId(), CANCEL_MESSAGE, now()));
      return new Claim(
          ClaimOutcome.CANCELLED,
          current.getId(),
          OperationItemStatus.CANCELLED,
          CANCEL_MESSAGE,
          null);
    }
    ClaimOutcome outcome =
        switch (status) {
          case PROCESSING, PENDING -> ClaimOutcome.IN_PROGRESS;
          case CANCELLED -> ClaimOutcome.CANCELLED;
          case SUCCEEDED, FAILED, UNKNOWN -> ClaimOutcome.REPLAY;
        };
    return new Claim(
        outcome, current.getId(), status, current.getMessage(), current.getDetailJson());
  }

  /** T2: sucesso CONFIRMADO. */
  @Transactional
  public boolean succeed(Long itemId, String message, String detailJson) {
    return finish(
        itemId,
        OperationItemStatus.SUCCEEDED,
        message,
        detailJson,
        List.of("PROCESSING", "UNKNOWN"));
  }

  /** T2: falha CONFIRMADA (nada foi entregue/gravado). */
  @Transactional
  public boolean fail(Long itemId, String message, String detailJson) {
    return finish(
        itemId, OperationItemStatus.FAILED, message, detailJson, List.of("PROCESSING", "UNKNOWN"));
  }

  /** T2: resultado NÃO confirmado. Só sai de PROCESSING; nunca regride um resultado já definido. */
  @Transactional
  public boolean unknown(Long itemId, String message, String detailJson) {
    return finish(itemId, OperationItemStatus.UNKNOWN, message, detailJson, List.of("PROCESSING"));
  }

  private boolean finish(
      Long itemId,
      OperationItemStatus status,
      String message,
      String detailJson,
      Collection<String> allowedFrom) {
    int rows =
        items.finish(itemId, status.name(), truncate(message), detailJson, now(), allowedFrom);
    if (rows == 0) {
      log.warn(
          "Item {} não pôde ir a {}: já não está em {} (resultado já registrado por outro caminho).",
          itemId,
          status,
          allowedFrom);
    }
    return rows == 1;
  }

  /**
   * Registra o lote (cada destinatário PENDING). Idempotente; repetir com destinatários diferentes
   * é recusado.
   */
  @Transactional(isolation = Isolation.READ_COMMITTED)
  public OperationStatusResponse register(
      String key, IdempotentOperationType type, AuthenticatedUser user, List<String> recipients) {
    validateKey(key);
    requireRoleFor(type, user);
    List<String> distinct = recipients.stream().distinct().sorted().toList();
    String hash = Fingerprint.of(type, distinct);
    LocalDateTime now = now();

    operations.insertIfAbsent(key, type.name(), user.getId(), user.getUsername(), hash, now);
    IdempotentOperation op = loadOwned(key, type, user);
    if (op.getRegistrationHash() != null && !op.getRegistrationHash().equals(hash)) {
      throw OperationException.payloadMismatch();
    }
    for (String ref : distinct) {
      items.insertPendingIfAbsent(op.getId(), ref, now);
    }
    return build(op);
  }

  /** Consulta o estado real. Não dispara nenhum envio. 404 se não existir ou não for visível. */
  @Transactional(isolation = Isolation.READ_COMMITTED)
  public OperationStatusResponse status(String key, AuthenticatedUser user) {
    IdempotentOperation op = requireVisible(key, user);
    recoverStale(op.getId(), now());
    return build(op);
  }

  /**
   * Cancela o que AINDA NÃO foi processado. Itens em PROCESSING ou já concluídos não são tocados
   * (uma mensagem enviada não pode ser retirada). Operação já concluída: 409. Repetir é seguro.
   */
  @Transactional(isolation = Isolation.READ_COMMITTED)
  public OperationStatusResponse cancel(String key, AuthenticatedUser user) {
    Long operationId = requireVisible(key, user).getId();
    // Mesma ordem de locks do claim: operação primeiro, itens depois (evita deadlock com um claim
    // concorrente). A releitura abaixo enxerga o estado confirmado depois do lock.
    operations.lockRow(operationId);
    IdempotentOperation op =
        operations.findById(operationId).orElseThrow(OperationException::notFound);
    LocalDateTime now = now();
    recoverStale(op.getId(), now);

    if (op.isCancelRequested()) {
      return build(op); // idempotente
    }
    OperationStatusResponse before = build(op);
    if (before.state().isSettled()) {
      throw OperationException.notCancellable(before.state().name());
    }
    // 1º marca o pedido (bloqueia novos claim); 2º cancela os PENDING. Um claim concorrente ou
    // ganhou antes (item PROCESSING, intocado) ou perde para este UPDATE.
    operations.markCancelRequested(op.getId(), user.getUsername(), now);
    items.cancelPending(op.getId(), CANCEL_MESSAGE, now);
    return build(operations.findById(op.getId()).orElseThrow());
  }

  /** Recuperação na inicialização e sob demanda: PROCESSING antigo vira UNKNOWN (nunca reenvia). */
  @Transactional
  public int recoverAllStale() {
    LocalDateTime now = now();
    int rows =
        items.markAllStaleProcessingUnknown(now.minus(processingTimeout), STALE_MESSAGE, now);
    if (rows > 0) {
      log.warn("{} item(ns) de operação marcado(s) como UNKNOWN por interrupção.", rows);
    }
    return rows;
  }

  private void recoverStale(Long operationId, LocalDateTime now) {
    items.markStaleProcessingUnknown(operationId, now.minus(processingTimeout), STALE_MESSAGE, now);
  }

  // ---- leitura/validação -------------------------------------------------------------------

  private static void validateKey(String key) {
    if (key == null || !VALID_KEY.matcher(key).matches()) {
      throw OperationException.invalidKey();
    }
  }

  private static void requireRoleFor(IdempotentOperationType type, AuthenticatedUser user) {
    if (type != IdempotentOperationType.NOTIFICATION_CLIENT && user.getRole() != Role.MANAGER) {
      throw new org.springframework.security.access.AccessDeniedException(
          "Acesso negado a este tipo de operação");
    }
  }

  private IdempotentOperation loadOwned(
      String key, IdempotentOperationType type, AuthenticatedUser user) {
    IdempotentOperation op =
        operations.findByOperationKey(key).orElseThrow(OperationException::keyConflict);
    if (!op.getOwnerUserId().equals(user.getId()) || op.getOperationType() != type) {
      throw OperationException.keyConflict();
    }
    return op;
  }

  /** Dono ou gerente; qualquer outro caso é "não encontrada" (não confirma que a chave existe). */
  private IdempotentOperation requireVisible(String key, AuthenticatedUser user) {
    if (key == null || !VALID_KEY.matcher(key).matches()) {
      throw OperationException.notFound();
    }
    IdempotentOperation op =
        operations.findByOperationKey(key).orElseThrow(OperationException::notFound);
    boolean owner = op.getOwnerUserId().equals(user.getId());
    if (!owner && user.getRole() != Role.MANAGER) {
      throw OperationException.notFound();
    }
    return op;
  }

  private IdempotentOperationItem loadItem(Long operationId, String ref) {
    return items
        .findByOperationIdAndRecipientRef(operationId, ref)
        .orElseThrow(() -> new IllegalStateException("Item de operação não encontrado: " + ref));
  }

  private static void assertSamePayload(IdempotentOperationItem item, String requestHash) {
    if (item.getRequestHash() != null && !item.getRequestHash().equals(requestHash)) {
      throw OperationException.payloadMismatch();
    }
  }

  private OperationStatusResponse build(IdempotentOperation op) {
    List<IdempotentOperationItem> rows = items.findByOperationIdOrderByIdAsc(op.getId());
    OperationCounts counts =
        OperationCounts.of(rows.stream().map(IdempotentOperationItem::getStatus).toList());
    List<OperationItemResponse> view =
        rows.stream()
            .sorted(Comparator.comparing(IdempotentOperationItem::getId))
            .map(
                i ->
                    new OperationItemResponse(
                        i.getRecipientRef(),
                        i.getStatus(),
                        i.getMessage(),
                        parse(i.getDetailJson()),
                        i.getFinishedAt()))
            .toList();
    return new OperationStatusResponse(
        op.getOperationKey(),
        op.getOperationType(),
        OperationState.derive(counts),
        op.isCancelRequested(),
        counts,
        view,
        op.getCreatedAt(),
        op.getUpdatedAt());
  }

  private JsonNode parse(String json) {
    if (json == null || json.isBlank()) {
      return null;
    }
    try {
      return objectMapper.readTree(json);
    } catch (Exception e) {
      return null;
    }
  }

  private static String truncate(String text) {
    if (text == null) {
      return null;
    }
    return text.length() <= MAX_MESSAGE_LENGTH ? text : text.substring(0, MAX_MESSAGE_LENGTH);
  }

  private static LocalDateTime now() {
    return LocalDateTime.now(BRAZIL_ZONE);
  }
}
