package com.hortifruti.sl.hortifruti.model.cielo;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** Estado atual dos dados Cielo: uma linha por estabelecimento. */
@Entity
@Table(name = "cielo_carga")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class CieloCarga {

  @Id private String estabelecimento;

  @Column(name = "historico_inicio")
  private LocalDate historicoInicio;

  @Column(name = "historico_fim")
  private LocalDate historicoFim;

  @Column(name = "hoje_data")
  private LocalDate hojeData;

  @Column(name = "hoje_ate_hora")
  private LocalTime hojeAteHora;

  /** Horário de Brasília (America/Sao_Paulo), sem fuso na coluna. */
  @Column(name = "atualizado_em", nullable = false)
  private LocalDateTime atualizadoEm;

  @Column(name = "atualizado_por")
  private String atualizadoPor;

  /** Lista de avisos (4.2) serializada em JSON. */
  @Column(columnDefinition = "TEXT")
  private String avisos;

  /** Menor início entre histórico e hoje. */
  public LocalDate periodoInicio() {
    if (historicoInicio == null) {
      return hojeData;
    }
    return hojeData != null && hojeData.isBefore(historicoInicio) ? hojeData : historicoInicio;
  }

  /** Maior fim entre histórico e hoje. */
  public LocalDate periodoFim() {
    if (historicoFim == null) {
      return hojeData;
    }
    return hojeData != null && hojeData.isAfter(historicoFim) ? hojeData : historicoFim;
  }
}
