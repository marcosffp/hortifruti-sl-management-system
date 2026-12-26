package com.hortifruti.sl.hortifruti.service.migration;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * Executa {@link LegacyStorageMigrationService} uma vez, no boot, SOMENTE se {@code
 * legacy-migration.enabled=true} (variável {@code LEGACY_MIGRATION_ENABLED}). Por padrão roda em
 * dry-run (só conta e registra no log); para migrar de verdade, {@code
 * LEGACY_MIGRATION_DRY_RUN=false}. Sem endpoint HTTP: não amplia a superfície de ataque. Depois de
 * usar, remover as variáveis.
 */
@Slf4j
@Component
@ConditionalOnProperty(name = "legacy-migration.enabled", havingValue = "true")
class LegacyStorageMigrationRunner implements ApplicationRunner {

  private final LegacyStorageMigrationService service;
  private final boolean dryRun;

  LegacyStorageMigrationRunner(
      LegacyStorageMigrationService service,
      @Value("${legacy-migration.dry-run:true}") boolean dryRun) {
    this.service = service;
    this.dryRun = dryRun;
  }

  /**
   * Roda em segundo plano: migrar leva ~1 s por arquivo, e um runner que bloqueia o boot estoura o
   * healthcheck do Railway (100 s) e derruba o deploy no meio da migração (aconteceu em 16/12/2026,
   * com 64 de 71 XMLs migrados). Em thread própria o app sobe normalmente.
   */
  @Override
  public void run(ApplicationArguments args) {
    Thread thread = new Thread(this::migrate, "legacy-storage-migration");
    thread.setDaemon(true);
    thread.start();
  }

  void migrate() {
    log.info("[LegacyStorageMigration] iniciando em segundo plano (dryRun={})", dryRun);
    try {
      service.migrate(dryRun);
    } catch (RuntimeException e) {
      // Nunca derruba o boot da aplicação por causa da migração.
      log.error("[LegacyStorageMigration] erro inesperado: {}", e.toString(), e);
    }
  }
}
