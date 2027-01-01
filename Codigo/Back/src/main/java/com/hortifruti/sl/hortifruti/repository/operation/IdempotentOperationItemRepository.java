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

  // ---- Recuperação (PROCESSING antigo -> UNKNOWN) --------------------------------------------
  //
  // Por que em DUAS etapas (Etapa 6): um UPDATE único sobre `status = 'PROCESSING' AND claimed_at <
  // :cutoff` é planejado pelo índice secundário (status, claimed_at) e, ao parar a varredura, trava
  // também a primeira entrada FORA do intervalo, que é o item recém-assumido por outra transação
  // (primeiro no índice, depois na PK). O `finish` dessa transação trava na ordem inversa (PK,
  // depois
  // índice): deadlock intermitente, com o `finish` (o resultado de um envio) como vítima.
  // Aqui a seleção dos ids é leitura consistente (sem locks, em READ COMMITTED e REPEATABLE READ) e
  // o
  // UPDATE entra pela PK, a mesma ordem do `finish`. A condição de estado é repetida no UPDATE
  // (compare-and-set): uma linha que deixou de estar vencida entre as duas etapas não é tocada.

  /** Ids de itens da operação presos em PROCESSING desde antes de {@code cutoff}. Sem locks. */
  @Query(
      value =
          "SELECT id FROM idempotent_operation_item WHERE operation_id = :operationId AND status ="
              + " 'PROCESSING' AND claimed_at < :cutoff ORDER BY id",
      nativeQuery = true)
  List<Long> findStaleProcessingIds(
      @Param("operationId") Long operationId, @Param("cutoff") LocalDateTime cutoff);

  /** Ids de itens de QUALQUER operação presos em PROCESSING desde antes de {@code cutoff}. */
  @Query(
      value =
          "SELECT id FROM idempotent_operation_item WHERE status = 'PROCESSING' AND claimed_at <"
              + " :cutoff ORDER BY id",
      nativeQuery = true)
  List<Long> findAllStaleProcessingIds(@Param("cutoff") LocalDateTime cutoff);

  /** Etapa de escrita da recuperação: entra pela PK e repete a condição de estado. */
  @Modifying(flushAutomatically = true, clearAutomatically = true)
  @Query(
      value =
          "UPDATE idempotent_operation_item SET status = 'UNKNOWN', message = :message,"
              + " finished_at = :now, updated_at = :now WHERE id IN (:ids) AND status ="
              + " 'PROCESSING' AND claimed_at < :cutoff",
      nativeQuery = true)
  int markProcessingUnknownByIds(
      @Param("ids") Collection<Long> ids,
      @Param("cutoff") LocalDateTime cutoff,
      @Param("message") String message,
      @Param("now") LocalDateTime now);

  /**
   * Recuperação: item preso em PROCESSING (queda do processo, resposta nunca registrada) passa a
   * UNKNOWN — NUNCA a sucesso nem a falha, e nunca é reenviado.
   */
  default int markStaleProcessingUnknown(
      Long operationId, LocalDateTime cutoff, String message, LocalDateTime now) {
    return markByIds(findStaleProcessingIds(operationId, cutoff), cutoff, message, now);
  }

  /** Recuperação global (inicialização): mesmo critério, em todas as operações. */
  default int markAllStaleProcessingUnknown(
      LocalDateTime cutoff, String message, LocalDateTime now) {
    return markByIds(findAllStaleProcessingIds(cutoff), cutoff, message, now);
  }

  private int markByIds(List<Long> ids, LocalDateTime cutoff, String message, LocalDateTime now) {
    int updated = 0;
    for (int from = 0; from < ids.size(); from += 500) { // lotes: lista de IN limitada
      List<Long> lote = ids.subList(from, Math.min(from + 500, ids.size()));
      updated += markProcessingUnknownByIds(lote, cutoff, message, now);
    }
    return updated;
  }
}
