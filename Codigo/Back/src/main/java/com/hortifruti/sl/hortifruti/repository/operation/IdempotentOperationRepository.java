package com.hortifruti.sl.hortifruti.repository.operation;

import com.hortifruti.sl.hortifruti.model.operation.IdempotentOperation;
import java.time.LocalDateTime;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface IdempotentOperationRepository extends JpaRepository<IdempotentOperation, Long> {

  Optional<IdempotentOperation> findByOperationKey(String operationKey);

  /**
   * Cria a operação SE a chave ainda não existe. O {@code INSERT} sobre a chave única torna o
   * "criar se não existir" atômico: de duas requisições simultâneas, só uma insere.
   *
   * <p>{@code ON DUPLICATE KEY UPDATE id = id} (e NÃO {@code INSERT ... ON DUPLICATE KEY}): numa
   * chave duplicada o {@code IGNORE} toma lock COMPARTILHADO no índice e o {@code UPDATE} seguinte
   * da transação pede lock exclusivo — com várias requisições simultâneas isso é deadlock de
   * upgrade (S→X), visto em teste com MySQL real. O {@code ON DUPLICATE KEY} toma o lock exclusivo
   * desde o início e as transações se enfileiram na mesma ordem (operação, depois item).
   */
  @Modifying(flushAutomatically = true, clearAutomatically = true)
  @Query(
      value =
          "INSERT INTO idempotent_operation (operation_key, operation_type, owner_user_id,"
              + " owner_username, registration_hash, created_at, updated_at) VALUES (:key, :type,"
              + " :ownerId, :ownerName, :registrationHash, :now, :now) ON DUPLICATE KEY UPDATE id"
              + " = id",
      nativeQuery = true)
  int insertIfAbsent(
      @Param("key") String key,
      @Param("type") String type,
      @Param("ownerId") Long ownerId,
      @Param("ownerName") String ownerName,
      @Param("registrationHash") String registrationHash,
      @Param("now") LocalDateTime now);

  /**
   * Trava a linha da operação (lock exclusivo até o fim da transação) e limpa o contexto de
   * persistência, para a próxima leitura enxergar o estado confirmado. Existe para impor UMA ordem
   * de locks — operação primeiro, itens depois — em todo caminho que toca os dois (claim e cancel);
   * sem ela, tocar nos itens antes da operação inverte a ordem e causa deadlock sob concorrência.
   */
  @Modifying(flushAutomatically = true, clearAutomatically = true)
  @Query(value = "UPDATE idempotent_operation SET id = id WHERE id = :id", nativeQuery = true)
  int lockRow(@Param("id") Long id);

  /** Registra o pedido de cancelamento (uma vez). Bloqueia novos {@code claim} da operação. */
  @Modifying(flushAutomatically = true, clearAutomatically = true)
  @Query(
      "UPDATE IdempotentOperation o SET o.cancelRequestedAt = :now, o.cancelRequestedBy = :by,"
          + " o.updatedAt = :now WHERE o.id = :id AND o.cancelRequestedAt IS NULL")
  int markCancelRequested(
      @Param("id") Long id, @Param("by") String by, @Param("now") LocalDateTime now);
}
