package com.hortifruti.sl.hortifruti.repository.operation;

import com.hortifruti.sl.hortifruti.model.operation.IdempotentOperationItem;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * Toda transição de estado é um {@code UPDATE ... WHERE status = <estado esperado>}
 * (compare-and-set): o banco decide quem ganha a corrida, e o retorno (linhas afetadas) diz se esta
 * chamada foi a vencedora. Nenhum método lê-e-depois-escreve.
 */
public interface IdempotentOperationItemRepository
    extends JpaRepository<IdempotentOperationItem, Long> {

  Optional<IdempotentOperationItem> findByOperationIdAndRecipientRef(
      Long operationId, String recipientRef);

  List<IdempotentOperationItem> findByOperationIdOrderByIdAsc(Long operationId);

  @Modifying(flushAutomatically = true, clearAutomatically = true)
  @Query(
      value =
          "INSERT INTO idempotent_operation_item (operation_id, recipient_ref, status,"
              + " created_at, updated_at) VALUES (:operationId, :ref, 'PENDING', :now, :now) ON"
              + " DUPLICATE KEY UPDATE id = id",
      nativeQuery = true)
  int insertPendingIfAbsent(
      @Param("operationId") Long operationId,
      @Param("ref") String ref,
      @Param("now") LocalDateTime now);

  /**
   * PENDING → PROCESSING, só se a operação NÃO teve cancelamento pedido. De duas requisições
   * simultâneas sobre o mesmo item, só uma devolve 1 (e portanto só uma envia).
   */
  @Modifying(flushAutomatically = true, clearAutomatically = true)
  @Query(
      value =
          "UPDATE idempotent_operation_item i SET i.status = 'PROCESSING', i.request_hash ="
              + " :hash, i.claimed_at = :now, i.updated_at = :now WHERE i.id = :id AND i.status ="
              + " 'PENDING' AND NOT EXISTS (SELECT 1 FROM idempotent_operation o WHERE o.id ="
              + " i.operation_id AND o.cancel_requested_at IS NOT NULL)",
      nativeQuery = true)
  int claim(@Param("id") Long id, @Param("hash") String hash, @Param("now") LocalDateTime now);

  /**
   * Conclui o item. Só sai de {@code PROCESSING}, ou de {@code UNKNOWN} (a própria execução que
   * ficou sem confirmação trouxe evidência tardia: foi o recuperador que marcou UNKNOWN por
   * timeout). Nunca sobrescreve SUCCEEDED/FAILED/CANCELLED.
   */
  @Modifying(flushAutomatically = true, clearAutomatically = true)
  @Query(
      value =
          "UPDATE idempotent_operation_item SET status = :status, message = :message, detail_json"
              + " = :detail, finished_at = :now, updated_at = :now WHERE id = :id AND status IN"
              + " (:allowedFrom)",
      nativeQuery = true)
  int finish(
      @Param("id") Long id,
      @Param("status") String status,
      @Param("message") String message,
      @Param("detail") String detail,
      @Param("now") LocalDateTime now,
      @Param("allowedFrom") Collection<String> allowedFrom);

  /** Cancela os itens ainda NÃO processados da operação. PROCESSING e fechados não são tocados. */
  @Modifying(flushAutomatically = true, clearAutomatically = true)
  @Query(
      value =
          "UPDATE idempotent_operation_item SET status = 'CANCELLED', message = :message,"
              + " finished_at = :now, updated_at = :now WHERE operation_id = :operationId AND status"
              + " = 'PENDING'",
      nativeQuery = true)
  int cancelPending(
      @Param("operationId") Long operationId,
      @Param("message") String message,
      @Param("now") LocalDateTime now);

  /** Um item PENDING isolado (ex.: criado depois do cancelamento) vira CANCELLED. */
  @Modifying(flushAutomatically = true, clearAutomatically = true)
  @Query(
      value =
          "UPDATE idempotent_operation_item SET status = 'CANCELLED', message = :message,"
              + " finished_at = :now, updated_at = :now WHERE id = :id AND status = 'PENDING'",
      nativeQuery = true)
  int cancelPendingItem(
      @Param("id") Long id, @Param("message") String message, @Param("now") LocalDateTime now);

  /**
   * Recuperação: item preso em PROCESSING (queda do processo, resposta nunca registrada) passa a
   * UNKNOWN — NUNCA a sucesso nem a falha, e nunca é reenviado.
   */
  @Modifying(flushAutomatically = true, clearAutomatically = true)
  @Query(
      value =
          "UPDATE idempotent_operation_item SET status = 'UNKNOWN', message = :message,"
              + " finished_at = :now, updated_at = :now WHERE operation_id = :operationId AND"
              + " status = 'PROCESSING' AND claimed_at < :cutoff",
      nativeQuery = true)
  int markStaleProcessingUnknown(
      @Param("operationId") Long operationId,
      @Param("cutoff") LocalDateTime cutoff,
      @Param("message") String message,
      @Param("now") LocalDateTime now);

  /** Recuperação global (inicialização): mesmo critério, em todas as operações. */
  @Modifying(flushAutomatically = true, clearAutomatically = true)
  @Query(
      value =
          "UPDATE idempotent_operation_item SET status = 'UNKNOWN', message = :message,"
              + " finished_at = :now, updated_at = :now WHERE status = 'PROCESSING' AND claimed_at"
              + " < :cutoff",
      nativeQuery = true)
  int markAllStaleProcessingUnknown(
      @Param("cutoff") LocalDateTime cutoff,
      @Param("message") String message,
      @Param("now") LocalDateTime now);
}
