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
 * Um destinatário/alvo de uma {@link IdempotentOperation}. Somente leitura: as transições são
 * {@code UPDATE} condicionais ao estado atual (compare-and-set), o que as torna seguras sob
 * concorrência sem lock em memória. Não guarda segredos: só estado, mensagem curta e um resumo JSON
 * do resultado.
 */
@Entity
@Table(name = "idempotent_operation_item")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class IdempotentOperationItem {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  @Column(name = "operation_id", nullable = false, updatable = false)
  private Long operationId;

  @Column(name = "recipient_ref", nullable = false, length = 120, updatable = false)
  private String recipientRef;

  @Enumerated(EnumType.STRING)
  @Column(name = "status", nullable = false, length = 20)
  private OperationItemStatus status;

  @Column(name = "request_hash", length = 64)
  private String requestHash;

  @Column(name = "message", length = 500)
  private String message;

  @Column(name = "detail_json", columnDefinition = "TEXT")
  private String detailJson;

  @Column(name = "claimed_at")
  private LocalDateTime claimedAt;

  @Column(name = "finished_at")
  private LocalDateTime finishedAt;

  @Column(name = "created_at", nullable = false, updatable = false)
  private LocalDateTime createdAt;

  @Column(name = "updated_at", nullable = false)
  private LocalDateTime updatedAt;
}
