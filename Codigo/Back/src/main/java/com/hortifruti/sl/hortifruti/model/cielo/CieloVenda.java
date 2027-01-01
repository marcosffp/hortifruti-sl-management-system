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
import java.time.LocalTime;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Uma venda da Cielo. Valores em centavos inteiros. Deliberadamente SEM número de cartão, TID, ID
 * de Pix nem dados do pagador — esses campos são lidos do CSV e descartados.
 */
@Entity
@Table(name = "cielo_venda")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder(toBuilder = true)
public class CieloVenda {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  @Column(nullable = false)
  private String estabelecimento;

  @Column(name = "data_venda", nullable = false)
  private LocalDate dataVenda;

  @Column(name = "hora_venda", nullable = false)
  private LocalTime horaVenda;

  /** Texto original da Cielo (ex.: "Crédito à vista"). */
  @Column(name = "forma_pagamento", nullable = false)
  private String formaPagamento;

  @Enumerated(EnumType.STRING)
  @Column(name = "forma_categoria", nullable = false)
  private CieloFormaCategoria formaCategoria;

  private String bandeira;

  @Column(name = "valor_bruto_cent", nullable = false)
  private long valorBrutoCent;

  /** Sempre negativo ou zero. */
  @Column(name = "taxa_cent", nullable = false)
  private long taxaCent;

  /** Nulo quando não há como saber (venda de hoje sem estimativa possível). */
  @Column(name = "valor_liquido_cent")
  private Long valorLiquidoCent;

  @Column(nullable = false)
  private String status;

  @Enumerated(EnumType.STRING)
  @Column(name = "status_categoria", nullable = false)
  private CieloStatusCategoria statusCategoria;

  private String motivo;

  @Column(name = "data_lancamento")
  private LocalDate dataLancamento;

  @Column(name = "data_prevista_pagamento")
  private LocalDate dataPrevistaPagamento;

  @Column(nullable = false)
  private boolean estimado;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false)
  private CieloOrigem origem;

  @Column(nullable = false)
  private String nsu;

  @Column(name = "codigo_autorizacao")
  private String codigoAutorizacao;

  @Column(name = "numero_maquina")
  private String numeroMaquina;

  @Column(name = "tipo_captura")
  private String tipoCaptura;

  private Integer parcelas;

  public String chave() {
    return estabelecimento + "|" + dataVenda + "|" + formaPagamento + "|" + nsu;
  }

  public String rotuloForma() {
    return formaCategoria.rotulo(formaPagamento);
  }
}
