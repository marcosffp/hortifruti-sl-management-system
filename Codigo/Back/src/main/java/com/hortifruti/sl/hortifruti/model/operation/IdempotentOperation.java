package com.hortifruti.sl.hortifruti.model.operation;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDateTime;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * Operação com efeito externo identificada por uma chave gerada pelo CLIENTE ({@code
 * operationKey}). A linha só é criada por {@code INSERT ... ON DUPLICATE KEY} e alterada por {@code
 * UPDATE} condicional (ver o repositório): a corrida entre duas requisições é resolvida pelo banco,
 * não por leitura-e-escrita em memória. Por isso a entidade é somente leitura.
 */
@Entity
@Table(name = "idempotent_operation")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class IdempotentOperation {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  @Column(name = "operation_key", nullable = false, length = 64, updatable = false)
  private String operationKey;

  @Enumerated(EnumType.STRING)
  @Column(name = "operation_type", nullable = false, length = 40, updatable = false)
  private IdempotentOperationType operationType;

  @Column(name = "owner_user_id", nullable = false, updatable = false)
  private Long ownerUserId;

  @Column(name = "owner_username", nullable = false, updatable = false)
  private String ownerUsername;

  /** Impressão digital do lote registrado (lista de destinatários etc.), quando houve registro. */
  @Column(name = "registration_hash", length = 64)
  private String registrationHash;

  @Column(name = "cancel_requested_at")
  private LocalDateTime cancelRequestedAt;

  @Column(name = "cancel_requested_by")
  private String cancelRequestedBy;

  @Column(name = "created_at", nullable = false, updatable = false)
  private LocalDateTime createdAt;

  @Column(name = "updated_at", nullable = false)
  private LocalDateTime updatedAt;

  public boolean isCancelRequested() {
    return cancelRequestedAt != null;
  }
}
