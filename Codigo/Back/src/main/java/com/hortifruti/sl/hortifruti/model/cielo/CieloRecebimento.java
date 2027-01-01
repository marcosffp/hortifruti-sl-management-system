package com.hortifruti.sl.hortifruti.model.cielo;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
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

/**
 * O que cai em uma data de pagamento, por forma e por exato/estimado. Derivada e salva a cada
 * envio. NÃO guarda "já caiu"/"ainda vai cair": isso depende da data atual e é calculado na
 * consulta.
 */
@Entity
@Table(name = "cielo_recebimento")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class CieloRecebimento {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  @Column(nullable = false)
  private String estabelecimento;

  @Column(name = "data_pagamento", nullable = false)
  private LocalDate dataPagamento;

  @Enumerated(EnumType.STRING)
  @Column(name = "forma_categoria", nullable = false)
  private CieloFormaCategoria formaCategoria;

  @Column(name = "forma_rotulo", nullable = false)
  private String formaRotulo;

  @Column(nullable = false)
  private boolean estimado;

  @Column(name = "qtd_vendas", nullable = false)
  private int qtdVendas;

  @Column(name = "bruto_cent", nullable = false)
  private long brutoCent;

  @Column(name = "taxa_cent", nullable = false)
  private long taxaCent;

  @Column(name = "liquido_cent", nullable = false)
  private long liquidoCent;
}
