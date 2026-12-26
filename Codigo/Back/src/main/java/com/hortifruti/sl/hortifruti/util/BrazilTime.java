package com.hortifruti.sl.hortifruti.util;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;

/**
 * Relógio de parede do negócio: sempre {@code America/Sao_Paulo}, independente do fuso do servidor.
 *
 * <p>O servidor de produção roda em UTC. {@code LocalDate.now()} e {@code LocalDateTime.now()} sem
 * argumento usam o fuso da JVM: depois das 21h em São Paulo o "hoje" já seria o dia seguinte, e os
 * horários gravados ficariam 3h à frente dos que as entidades gravam nos {@code @PrePersist} (que
 * já usam este fuso). Por isso o código de produção não deve chamar {@code now()} sem fuso; a regra
 * {@code TimeZoneRulesTest} (ArchUnit) falha o build se isso voltar a acontecer.
 *
 * <p>Instantes ({@code Instant.now()}) não dependem de fuso e continuam como estão.
 */
public final class BrazilTime {

  public static final ZoneId ZONE = ZoneId.of("America/Sao_Paulo");

  private BrazilTime() {}

  /** Data de hoje no Brasil. */
  public static LocalDate today() {
    return LocalDate.now(ZONE);
  }

  /** Data e hora de agora no Brasil. */
  public static LocalDateTime now() {
    return LocalDateTime.now(ZONE);
  }
}
