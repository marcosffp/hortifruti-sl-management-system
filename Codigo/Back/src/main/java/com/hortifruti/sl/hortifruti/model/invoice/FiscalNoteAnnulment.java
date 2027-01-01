package com.hortifruti.sl.hortifruti.model.invoice;

import jakarta.persistence.*;
import java.time.LocalDateTime;
import java.time.ZoneId;
import lombok.*;

/** Vínculo entre uma NF-e de venda e a NF-e de entrada emitida para anular seus efeitos. */
@Entity
@Table(
    name = "fiscal_note_annulment",
    uniqueConstraints = {
      @UniqueConstraint(name = "uk_fiscal_note_annulment_ref", columnNames = "annulment_ref"),
      @UniqueConstraint(
          name = "uk_fiscal_note_annulment_active",
          columnNames = {"original_ref", "active_slot"})
    })
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class FiscalNoteAnnulment {

  private static final ZoneId BRAZIL_ZONE = ZoneId.of("America/Sao_Paulo");

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  @Column(name = "original_ref", nullable = false, length = 100)
  private String originalRef;

  @Column(name = "original_number", nullable = false, length = 20)
  private String originalNumber;

  @Column(name = "original_access_key", nullable = false, length = 44)
  private String originalAccessKey;

  @Column(name = "annulment_ref", nullable = false, length = 100)
  private String annulmentRef;

  @Enumerated(EnumType.STRING)
  @Column(name = "status", nullable = false, length = 20)
  private AnnulmentStatus status;

  @Column(name = "annulment_number", length = 20)
  private String annulmentNumber;

  @Column(name = "annulment_access_key", length = 44)
  private String annulmentAccessKey;

  @Column(name = "sefaz_status", length = 10)
  private String sefazStatus;

  @Column(name = "sefaz_message", length = 1000)
  private String sefazMessage;

  /**
   * 1 enquanto ativa (PROCESSING/AUTHORIZED), null quando REJECTED/CANCELLED — ver migration V19.
   */
  @Column(name = "active_slot")
  private Integer activeSlot;

  @Column(name = "created_at", nullable = false, updatable = false)
  private LocalDateTime createdAt;

  @Column(name = "updated_at", nullable = false)
  private LocalDateTime updatedAt;

  @PrePersist
  protected void onCreate() {
    LocalDateTime now = LocalDateTime.now(BRAZIL_ZONE);
    this.createdAt = now;
    this.updatedAt = now;
  }

  @PreUpdate
  protected void onUpdate() {
    this.updatedAt = LocalDateTime.now(BRAZIL_ZONE);
  }

  public void applyStatus(AnnulmentStatus newStatus) {
    this.status = newStatus;
    this.activeSlot =
        newStatus == AnnulmentStatus.REJECTED || newStatus == AnnulmentStatus.CANCELLED ? null : 1;
  }
}
