package com.hortifruti.sl.hortifruti.model.cielo;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDate;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** Quantas vendas de cada dia entraram em um recebimento (monta "134 vendas, de 06 a 10/12"). */
@Entity
@Table(name = "cielo_recebimento_dia_venda")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class CieloRecebimentoDiaVenda {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  @Column(name = "recebimento_id", nullable = false)
  private Long recebimentoId;

  @Column(name = "data_venda", nullable = false)
  private LocalDate dataVenda;

  @Column(nullable = false)
  private int qtd;
}
