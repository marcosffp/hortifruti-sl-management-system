package com.hortifruti.sl.hortifruti.model.operation;

import jakarta.persistence.*;
import java.time.LocalDateTime;
import java.time.ZoneId;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * Registro durável de uma operação com efeito externo (Focus NFe / Sicoob). Guarda a chave de
 * correlação ({@code externalRef}) escolhida por nós ANTES da chamada HTTP — é ela que permite
 * consultar o sistema externo depois e descobrir se a operação aconteceu mesmo sem resposta.
 *
 * <p>{@code @Version}: o job de reconciliação e a requisição original podem tocar a mesma linha; a
 * concorrência otimista faz o segundo a gravar falhar em vez de sobrescrever o desfecho.
 */
@Entity
@Table(name = "external_operation")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ExternalOperation {

  private static final ZoneId BRAZIL_ZONE = ZoneId.of("America/Sao_Paulo");
  private static final int MAX_ERROR_LENGTH = 500;

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  @Enumerated(EnumType.STRING)
  @Column(name = "operation_type", nullable = false, length = 30)
  private ExternalOperationType operationType;

  @Enumerated(EnumType.STRING)
  @Column(name = "status", nullable = false, length = 30)
  private ExternalOperationStatus status;

  @Column(name = "combined_score_id")
  private Long combinedScoreId;

  @Column(name = "external_ref", nullable = false, length = 100)
  private String externalRef;

  @Column(name = "attempts", nullable = false)
  private int attempts;

  @Column(name = "last_error", length = MAX_ERROR_LENGTH)
  private String lastError;

  @Column(name = "created_at", nullable = false, updatable = false)
  private LocalDateTime createdAt;

  @Column(name = "updated_at", nullable = false)
  private LocalDateTime updatedAt;

  @Column(name = "finished_at")
  private LocalDateTime finishedAt;

  /** Preenchido só quando um gerente encerrou a operação manualmente (auditoria). */
  @Column(name = "resolved_by")
  private String resolvedBy;

  @Version
  @Column(name = "version", nullable = false)
  private long version;

  public static ExternalOperation start(
      ExternalOperationType type, Long combinedScoreId, String externalRef) {
    ExternalOperation op = new ExternalOperation();
    op.operationType = type;
    op.combinedScoreId = combinedScoreId;
    op.externalRef = externalRef;
    op.status = ExternalOperationStatus.STARTED;
    LocalDateTime now = LocalDateTime.now(BRAZIL_ZONE);
    op.createdAt = now;
    op.updatedAt = now;
    return op;
  }

  public void markSucceeded() {
    transitionTo(ExternalOperationStatus.SUCCEEDED, null);
  }

  public void markFailed(String reason) {
    transitionTo(ExternalOperationStatus.FAILED, reason);
  }

  public void markUnknown(String reason) {
    transitionTo(ExternalOperationStatus.UNKNOWN, reason);
  }

  public void markExternalConfirmed(String reason) {
    transitionTo(ExternalOperationStatus.EXTERNAL_CONFIRMED, reason);
  }

  /**
   * Encerramento MANUAL: um gerente atesta que a operação externa NÃO aconteceu. Só vale para
   * operações sem desfecho conhecido ({@code STARTED}/{@code UNKNOWN}); {@code EXTERNAL_CONFIRMED}
   * não pode ser declarada "não executada" porque o sistema externo já a executou.
   */
  public void resolveManuallyAsNotExecuted(String user, String note) {
    if (status != ExternalOperationStatus.STARTED && status != ExternalOperationStatus.UNKNOWN) {
      throw new IllegalStateException(
          "Só operações STARTED ou UNKNOWN podem ser encerradas manualmente (atual: "
              + status
              + ")");
    }
    this.resolvedBy = user;
    transitionTo(ExternalOperationStatus.FAILED, "Encerrada manualmente por " + user + ": " + note);
  }

  /** Conta uma tentativa de reconciliação sem mudar o estado. */
  public void recordReconciliationAttempt(String note) {
    this.attempts++;
    this.lastError = truncate(note);
    this.updatedAt = LocalDateTime.now(BRAZIL_ZONE);
  }

  private void transitionTo(ExternalOperationStatus next, String reason) {
    if (!this.status.isOpen()) {
      throw new IllegalStateException(
          "Operação externa " + id + " já está encerrada (" + status + "); não pode ir a " + next);
    }
    this.status = next;
    this.lastError = truncate(reason);
    LocalDateTime now = LocalDateTime.now(BRAZIL_ZONE);
    this.updatedAt = now;
    if (!next.isOpen()) {
      this.finishedAt = now;
    }
  }

  private static String truncate(String text) {
    if (text == null) {
      return null;
    }
    return text.length() <= MAX_ERROR_LENGTH ? text : text.substring(0, MAX_ERROR_LENGTH);
  }
}
