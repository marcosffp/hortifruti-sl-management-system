package com.hortifruti.sl.hortifruti.model.purchase;

import jakarta.persistence.*;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import lombok.*;
import org.springframework.data.domain.AbstractAggregateRoot;

@Entity
@Table(
    name = "combined_scores",
    indexes = @Index(name = "idx_combined_scores_confirmed_at", columnList = "confirmed_at"))
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class CombinedScore extends AbstractAggregateRoot<CombinedScore> {

  private static final ZoneId BRAZIL_ZONE = ZoneId.of("America/Sao_Paulo");

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  @NotNull
  @Column(name = "client_id", nullable = false)
  private Long clientId;

  @Column(name = "confirmed_at")
  private LocalDate confirmedAt;

  @Column(name = "due_date")
  private LocalDate dueDate;

  /**
   * Período (inclusivo nas duas pontas) usado para buscar as compras na criação do agrupamento —
   * reaproveitado pelo recálculo ({@code CombinedScoreRecalculationService}). {@code null} em
   * agrupamentos criados antes deste registro existir e no boleto avulso (sem compras).
   */
  @Column(name = "period_start")
  private LocalDateTime periodStart;

  @Column(name = "period_end")
  private LocalDateTime periodEnd;

  @NotNull
  @Column(name = "total_value", nullable = false, precision = 15, scale = 2)
  private BigDecimal totalValue;

  @Enumerated(EnumType.STRING)
  @Column(name = "status", nullable = false, columnDefinition = "VARCHAR(30)")
  @Setter(AccessLevel.NONE)
  private Status status;

  @Setter(AccessLevel.NONE)
  @Column(name = "has_billet", nullable = false)
  private boolean hasBillet;

  @Setter(AccessLevel.NONE)
  @Column(name = "has_invoice", nullable = false)
  private boolean hasInvoice;

  @Setter(AccessLevel.NONE)
  @Column(name = "our_number", nullable = true)
  private String ourNumberSicoob;

  @Setter(AccessLevel.NONE)
  @Column(name = "your_number", nullable = true)
  private String yourNumber;

  @Setter(AccessLevel.NONE)
  @Column(name = "invoice_ref", nullable = true)
  private String invoiceRef;

  @OneToMany(mappedBy = "combinedScore", cascade = CascadeType.ALL, orphanRemoval = true)
  private List<GroupedProduct> groupedProducts;

  @Column(name = "updated_at", nullable = false)
  private LocalDateTime updatedAt;

  @Column(name = "created_at", nullable = false, updatable = false)
  private LocalDateTime createdAt;

  // ---------------------------------------------------------------------------------------------
  // Métodos de domínio (A-03). status, hasBillet, hasInvoice, invoiceRef e os números do boleto só
  // mudam por aqui, para que "status e flags andam juntos" seja garantido em código. Cada mudança
  // de status registra um CombinedScoreStatusChanged (histórico, C-05).
  // ---------------------------------------------------------------------------------------------

  /** Estado inicial de um agrupamento novo: PENDENTE, sem boleto nem NF. */
  public void abrir() {
    this.hasBillet = false;
    this.hasInvoice = false;
    mudarStatus(Status.PENDENTE, "Agrupamento criado");
  }

  public void registrarBoleto(String nossoNumero, String seuNumero) {
    this.hasBillet = true;
    this.ourNumberSicoob = nossoNumero;
    this.yourNumber = seuNumero;
  }

  public void registrarNota(String ref) {
    this.hasInvoice = true;
    this.invoiceRef = ref;
  }

  /** NF rejeitada/não autorizada: some a marca de NF, mas o status do agrupamento não muda. */
  public void descartarNotaRejeitada() {
    this.hasInvoice = false;
    this.invoiceRef = null;
  }

  public void confirmarPagamento() {
    mudarStatus(Status.PAGO, "Pagamento confirmado");
  }

  /** Cancelamento do agrupamento sem boleto/NF ativos (a linha permanece; compras ficam presas). */
  public void cancelar(String motivo) {
    mudarStatus(Status.CANCELADO, motivo);
  }

  /** Boleto cancelado: se ainda há NF o status só indica o boleto; senão o agrupamento cancela. */
  public void registrarCancelamentoDoBoleto() {
    this.hasBillet = false;
    mudarStatus(this.hasInvoice ? Status.CANCELADO_BOLETO : Status.CANCELADO, "Boleto cancelado");
  }

  /** NF cancelada: se ainda há boleto o status só indica a NF; senão o agrupamento cancela. */
  public void registrarCancelamentoDaNota() {
    this.hasInvoice = false;
    mudarStatus(
        this.hasBillet ? Status.CANCELADO_NOTA_FISCAL : Status.CANCELADO, "Nota fiscal cancelada");
  }

  /**
   * Status definido de fora (operação manual ou reconciliação com o Sicoob). Para {@code
   * CANCELADO_BOLETO} também zera {@code hasBillet}: o boleto já foi baixado no banco.
   */
  public void aplicarStatus(Status novo, String motivo) {
    if (novo == Status.CANCELADO_BOLETO) {
      this.hasBillet = false;
    }
    mudarStatus(novo, motivo);
  }

  private void mudarStatus(Status novo, String motivo) {
    Status anterior = this.status;
    if (anterior == novo) {
      return;
    }
    this.status = novo;
    registerEvent(new CombinedScoreStatusChanged(this, anterior, novo, motivo));
  }

  @PrePersist
  protected void onCreate() {
    if (this.status == null) {
      this.status = Status.PENDENTE;
    }
    this.createdAt = LocalDateTime.now(BRAZIL_ZONE);
    this.updatedAt = LocalDateTime.now(BRAZIL_ZONE);
  }

  @PreUpdate
  protected void onUpdate() {
    this.updatedAt = LocalDateTime.now(BRAZIL_ZONE);
  }
}
