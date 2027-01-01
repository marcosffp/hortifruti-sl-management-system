package com.hortifruti.sl.hortifruti.model.purchase;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import java.time.LocalDateTime;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * Histórico de transições de status de um agrupamento (C-05): de, para, quando, quem e por quê. Sem
 * FK de propósito (padrão dos logs do projeto): o histórico sobrevive à exclusão do agrupamento.
 */
@Entity
@Table(
    name = "combined_score_status_history",
    indexes =
        @Index(name = "idx_cs_status_history_combined_score", columnList = "combined_score_id"))
@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CombinedScoreStatusHistory {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  @Column(name = "combined_score_id", nullable = false)
  private Long combinedScoreId;

  @Enumerated(EnumType.STRING)
  @Column(name = "from_status", columnDefinition = "VARCHAR(30)")
  private Status fromStatus;

  @Enumerated(EnumType.STRING)
  @Column(name = "to_status", nullable = false, columnDefinition = "VARCHAR(30)")
  private Status toStatus;

  @Column(name = "changed_at", nullable = false)
  private LocalDateTime changedAt;

  @Column(name = "changed_by")
  private String changedBy;

  @Column(name = "reason")
  private String reason;
}
