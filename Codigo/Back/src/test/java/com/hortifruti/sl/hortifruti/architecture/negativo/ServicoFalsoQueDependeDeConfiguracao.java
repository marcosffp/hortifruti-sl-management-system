package com.hortifruti.sl.hortifruti.architecture.negativo;

import com.hortifruti.sl.hortifruti.service.realtime.RealtimeTicketService;
import org.springframework.stereotype.Service;

/**
 * Violações deliberadas (só para provar que as regras de config NÃO são vacuosas): uma classe de
 * "config" que é um {@code @Service} e depende de um service concreto, e um "service" que depende
 * de uma {@code @Configuration} concreta.
 */
@Service
public class ServicoFalsoQueDependeDeConfiguracao {
  RealtimeTicketService ticketService;
  ConfiguracaoFalsa configuracao;

  @org.springframework.transaction.annotation.Transactional
  public void logicaTransacionalNoLugarErrado() {}

  @org.springframework.context.annotation.Configuration
  public static class ConfiguracaoFalsa {}

  /** "handler" de transporte que alcança regras/repositórios de negócio. */
  public static class TransporteFalsoQueAlcancaNegocio {
    com.hortifruti.sl.hortifruti.repository.UserRepository usuarios;
  }

  /** Segundo mapper global declarado fora de {@code config.JacksonConfig}. */
  @org.springframework.context.annotation.Configuration
  public static class MapperEmLugarErrado {
    @org.springframework.context.annotation.Bean
    public com.fasterxml.jackson.databind.ObjectMapper outroMapper() {
      return new com.fasterxml.jackson.databind.ObjectMapper();
    }
  }
}
