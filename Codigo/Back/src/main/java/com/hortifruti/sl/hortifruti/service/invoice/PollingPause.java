package com.hortifruti.sl.hortifruti.service.invoice;

import org.springframework.stereotype.Component;

/**
 * Espera entre consultas de polling. Existe para que o tempo seja injetável: antes, os testes do
 * fluxo NF + boleto dormiam 10 s reais por tentativa (30 s de suíte).
 */
@FunctionalInterface
public interface PollingPause {

  void pause(long milliseconds) throws InterruptedException;

  @Component
  class Default implements PollingPause {
    @Override
    public void pause(long milliseconds) throws InterruptedException {
      Thread.sleep(milliseconds);
    }
  }
}
