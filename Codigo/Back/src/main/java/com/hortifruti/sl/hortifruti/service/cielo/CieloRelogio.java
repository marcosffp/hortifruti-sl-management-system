package com.hortifruti.sl.hortifruti.service.cielo;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * "Hoje" no fuso America/Sao_Paulo, calculado NA HORA da consulta (nunca salvo). O {@link Clock} é
 * injetável para teste (relógio simulado).
 */
@Component
public class CieloRelogio {

  public static final ZoneId FUSO = ZoneId.of("America/Sao_Paulo");

  private final Clock clock;

  @Autowired
  public CieloRelogio() {
    this(Clock.system(FUSO));
  }

  public CieloRelogio(Clock clock) {
    this.clock = clock.withZone(FUSO);
  }

  public LocalDate hoje() {
    return LocalDate.now(clock);
  }

  public LocalDateTime agora() {
    return LocalDateTime.now(clock);
  }
}
