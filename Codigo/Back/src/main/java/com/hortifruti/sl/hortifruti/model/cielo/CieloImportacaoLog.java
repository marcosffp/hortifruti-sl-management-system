package com.hortifruti.sl.hortifruti.model.cielo;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDateTime;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** Auditoria mínima: quem enviou, quando e quais arquivos. Nunca guarda conteúdo de venda. */
@Entity
@Table(name = "cielo_importacao_log")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class CieloImportacaoLog {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  @Column(nullable = false)
  private String estabelecimento;

  private String usuario;

  @Column(name = "enviado_em", nullable = false)
  private LocalDateTime enviadoEm;

  /** JSON: nome, tipo, tamanho, hash SHA-256, qtd de linhas. */
  @Column(columnDefinition = "TEXT")
  private String arquivos;

  /** "ok" ou "erro". */
  @Column(nullable = false)
  private String resultado;

  /** JSON com erros/avisos (somente mensagens, sem conteúdo de linhas). */
  @Column(columnDefinition = "TEXT")
  private String detalhes;
}
