package com.hortifruti.sl.hortifruti.service.migration;

import com.hortifruti.sl.hortifruti.model.finance.Statement;
import com.hortifruti.sl.hortifruti.model.invoice.FiscalNoteXmlStorage;
import com.hortifruti.sl.hortifruti.repository.finance.StatementRepository;
import com.hortifruti.sl.hortifruti.repository.invoice.FiscalNoteXmlStorageRepository;
import com.hortifruti.sl.hortifruti.service.storage.R2StorageService;
import com.hortifruti.sl.hortifruti.service.storage.StorageKeyGenerator;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Migra o resíduo binário legado para o R2 (C-08): XML de NF que só existe em {@code
 * fiscal_note_xml_storage.xml_content} e PDF de extrato que só existe em {@code
 * statements.file_path}. Os dois já têm {@code object_key} e o código de leitura prefere o R2,
 * então depois da migração a coluna legada fica vazia e deixa de ser fonte de verdade.
 *
 * <p>Seguro por construção: cada registro roda na sua transação; o objeto é enviado ao R2, baixado
 * de volta e comparado byte a byte, e só então a chave é gravada e a coluna legada esvaziada.
 * Qualquer falha (upload, verificação, banco) desfaz o upload e deixa o registro intacto.
 * Idempotente: registros já migrados não são mais candidatos.
 */
@Slf4j
@Service
public class LegacyStorageMigrationService {

  private final FiscalNoteXmlStorageRepository xmlRepository;
  private final StatementRepository statementRepository;
  private final R2StorageService r2StorageService;
  private final TransactionTemplate transactionTemplate;
  private final String environment;

  public LegacyStorageMigrationService(
      FiscalNoteXmlStorageRepository xmlRepository,
      StatementRepository statementRepository,
      R2StorageService r2StorageService,
      PlatformTransactionManager transactionManager,
      @Value("${r2.environment}") String environment) {
    this.xmlRepository = xmlRepository;
    this.statementRepository = statementRepository;
    this.r2StorageService = r2StorageService;
    this.transactionTemplate = new TransactionTemplate(transactionManager);
    this.environment = environment;
  }

  /** Contagem de um tipo de registro: candidatos, migrados e falhas. */
  public record Counts(int candidates, int migrated, int failed) {}

  public record Result(boolean dryRun, Counts fiscalXml, Counts statements) {}

  public Result migrate(boolean dryRun) {
    Counts xml =
        migrateAll(xmlRepository.findLegacyXmlIds(), dryRun, this::migrateXml, "XML de NF");
    Counts statements =
        migrateAll(
            statementRepository.findLegacyBlobIds(), dryRun, this::migrateStatement, "extrato");
    Result result = new Result(dryRun, xml, statements);
    log.info("[LegacyStorageMigration] resultado: {}", result);
    return result;
  }

  private interface Migration {
    boolean run(Long id);
  }

  private Counts migrateAll(List<Long> ids, boolean dryRun, Migration migration, String label) {
    if (dryRun) {
      log.info(
          "[LegacyStorageMigration] (dry-run) {} candidato(s) de {}: nada será alterado",
          ids.size(),
          label);
      return new Counts(ids.size(), 0, 0);
    }
    int migrated = 0;
    int failed = 0;
    for (Long id : ids) {
      try {
        if (Boolean.TRUE.equals(transactionTemplate.execute(status -> migration.run(id)))) {
          migrated++;
        } else {
          failed++;
        }
      } catch (RuntimeException e) {
        failed++;
        log.error("[LegacyStorageMigration] falha ao migrar {} id={}: {}", label, id, e.toString());
      }
    }
    return new Counts(ids.size(), migrated, failed);
  }

  private boolean migrateXml(Long id) {
    FiscalNoteXmlStorage storage = xmlRepository.findById(id).orElse(null);
    if (storage == null || storage.getObjectKey() != null || storage.getXmlContent() == null) {
      return false;
    }
    byte[] bytes = storage.getXmlContent().getBytes(StandardCharsets.UTF_8);
    String key =
        StorageKeyGenerator.generate("notas-fiscais", environment, storage.getRef(), "xml");
    return uploadVerified(
        bytes,
        key,
        "application/xml",
        () -> {
          storage.setObjectKey(key);
          storage.setXmlContent(null);
          xmlRepository.save(storage);
        });
  }

  private boolean migrateStatement(Long id) {
    Statement statement = statementRepository.findById(id).orElse(null);
    if (statement == null || statement.getObjectKey() != null || statement.getFilePath() == null) {
      return false;
    }
    byte[] bytes = statement.getFilePath();
    String key = StorageKeyGenerator.generate("extratos", environment, "legado-" + id, "pdf");
    return uploadVerified(
        bytes,
        key,
        "application/pdf",
        () -> {
          statement.setObjectKey(key);
          statement.setFilePath(null);
          statementRepository.save(statement);
        });
  }

  /**
   * Envia, baixa de volta e confere byte a byte; só então executa {@code persist}. Se qualquer
   * passo falhar, remove o objeto enviado e devolve {@code false} sem tocar no registro.
   */
  private boolean uploadVerified(byte[] bytes, String key, String contentType, Runnable persist) {
    boolean uploaded = false;
    try {
      r2StorageService.upload(bytes, key, contentType);
      uploaded = true;
      if (!Arrays.equals(bytes, r2StorageService.download(key))) {
        log.error("[LegacyStorageMigration] verificação falhou para key={}", key);
        undo(key);
        return false;
      }
      persist.run();
      return true;
    } catch (RuntimeException e) {
      if (uploaded) {
        undo(key);
      }
      throw e;
    }
  }

  private void undo(String key) {
    try {
      r2StorageService.delete(key);
    } catch (RuntimeException e) {
      log.error(
          "[LegacyStorageMigration] não foi possível remover o upload key={}: requer limpeza"
              + " manual no bucket",
          key);
    }
  }
}
