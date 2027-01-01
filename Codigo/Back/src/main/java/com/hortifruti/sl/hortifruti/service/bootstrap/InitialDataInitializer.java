package com.hortifruti.sl.hortifruti.service.bootstrap;

import lombok.RequiredArgsConstructor;
import org.springframework.boot.CommandLineRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/**
 * Runner dos dados iniciais (Etapa 2.5: antes {@code config.UserInitializer}). Só orquestra a ordem
 * original — usuários, catálogo se vazio, frete, reposição se corrompido — delegando cada passo, em
 * transação própria, a {@link InitialDataService}. A decodificação dos segredos Base64 é de {@code
 * config.Base64FilesInitializer} ({@code @Order(0)}), que roda antes.
 */
@Component
@RequiredArgsConstructor
@Order(1)
public class InitialDataInitializer implements CommandLineRunner {

  private final InitialDataService dados;

  @Override
  public void run(String... args) {
    dados.createInitialUsersIfEmpty();
    dados.populateCatalogIfEmpty();
    dados.createDefaultFreightConfigIfMissing();
    if (dados.catalogNeedsRepopulation()) {
      dados.replaceCatalog();
    }
  }
}
