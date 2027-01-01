# com.hortifruti.sl.hortifruti.service.migration

Migração pontual de dados legados para o R2 (XMLs de NF-e e extratos que ainda estavam em coluna do banco). Nenhum outro pacote depende deste; ele depende de `finance`, `invoice` e `storage`.

| Arquivo | Tipo | Responsabilidade |
|---|---|---|
| `LegacyStorageMigrationService.java` | `@Service` | Copia o conteúdo legado para o R2, verifica a gravação e só então esvazia a coluna antiga. |
| `LegacyStorageMigrationRunner.java` | runner de inicialização | Dispara a migração na subida da aplicação. |
