package com.hortifruti.sl.hortifruti.config.http;

import org.springframework.http.MediaType;

/**
 * Cabeçalho {@code Accept} que o {@code RestTemplate} enviava sozinho (derivado dos conversores
 * capazes de ler o tipo de resposta) e que o {@code RestClient} NÃO envia. Fixado aqui, com os
 * valores medidos no Spring 7.1.1, para que a migração não mude a requisição ao provedor.
 */
public final class LegacyAccept {

  private static final MediaType JSON_SUFIXO = MediaType.parseMediaType("application/*+json");

  /**
   * {@code getForObject(url, Map.class)}: {@code application/json, application/yaml,
   * application/*+json}.
   */
  public static final MediaType[] RESPOSTA_MAP = {
    MediaType.APPLICATION_JSON, MediaType.APPLICATION_YAML, JSON_SUFIXO
  };

  /**
   * Resposta {@code String}: {@code text/plain, application/json, application/yaml,
   * application/*+json, *}{@code /*}.
   */
  public static final MediaType[] RESPOSTA_STRING = {
    MediaType.TEXT_PLAIN,
    MediaType.APPLICATION_JSON,
    MediaType.APPLICATION_YAML,
    JSON_SUFIXO,
    MediaType.ALL
  };

  private LegacyAccept() {}
}
