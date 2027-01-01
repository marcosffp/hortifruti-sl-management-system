package com.hortifruti.sl.hortifruti.model.cielo;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Entity
@Table(name = "cielo_recusada")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class CieloRecusada {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  @Column(name = "venda_id", nullable = false)
  private Long vendaId;

  @Column(nullable = false)
  private boolean refeita;

  @Column(name = "refeita_por_venda_id")
  private Long refeitaPorVendaId;
}
