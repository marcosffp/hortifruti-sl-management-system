package com.hortifruti.sl.hortifruti.service.migration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.hortifruti.sl.hortifruti.exception.storage.StorageException;
import com.hortifruti.sl.hortifruti.model.finance.Statement;
import com.hortifruti.sl.hortifruti.model.invoice.FiscalNoteXmlStorage;
import com.hortifruti.sl.hortifruti.repository.finance.StatementRepository;
import com.hortifruti.sl.hortifruti.repository.invoice.FiscalNoteXmlStorageRepository;
import com.hortifruti.sl.hortifruti.service.storage.R2StorageService;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.transaction.PlatformTransactionManager;

class LegacyStorageMigrationServiceTest {

  private FiscalNoteXmlStorageRepository xmlRepository;
  private StatementRepository statementRepository;
  private R2StorageService r2;
  private LegacyStorageMigrationService service;
  private final Map<String, byte[]> bucket = new HashMap<>();

  @BeforeEach
  void setUp() {
    xmlRepository = mock(FiscalNoteXmlStorageRepository.class);
    statementRepository = mock(StatementRepository.class);
    r2 = mock(R2StorageService.class);
    service =
        new LegacyStorageMigrationService(
            xmlRepository, statementRepository, r2, mock(PlatformTransactionManager.class), "prod");
    when(r2.upload(any(), anyString(), anyString()))
        .thenAnswer(
            inv -> {
              bucket.put(inv.getArgument(1), inv.getArgument(0));
              return inv.getArgument(1);
            });
    when(r2.download(anyString())).thenAnswer(inv -> bucket.get(inv.<String>getArgument(0)));
    when(xmlRepository.findLegacyXmlIds()).thenReturn(List.of());
    when(statementRepository.findLegacyBlobIds()).thenReturn(List.of());
  }

  private FiscalNoteXmlStorage legacyXml(String content) {
    return FiscalNoteXmlStorage.builder().id(7L).ref("ref-7").xmlContent(content).build();
  }

  @Test
  void dryRunSoContaENaoMexeEmNada() {
    when(xmlRepository.findLegacyXmlIds()).thenReturn(List.of(7L, 8L));
    when(statementRepository.findLegacyBlobIds()).thenReturn(List.of(1L));

    var result = service.migrate(true);

    assertThat(result.fiscalXml().candidates()).isEqualTo(2);
    assertThat(result.statements().candidates()).isEqualTo(1);
    assertThat(result.fiscalXml().migrated()).isZero();
    verify(r2, never()).upload(any(), anyString(), anyString());
    verify(xmlRepository, never()).save(any());
  }

  @Test
  void migraXmlParaOR2EEsvaziaAColunaLegada() {
    FiscalNoteXmlStorage storage = legacyXml("<nfe>áé</nfe>");
    when(xmlRepository.findLegacyXmlIds()).thenReturn(List.of(7L));
    when(xmlRepository.findById(7L)).thenReturn(Optional.of(storage));

    var result = service.migrate(false);

    assertThat(result.fiscalXml()).isEqualTo(new LegacyStorageMigrationService.Counts(1, 1, 0));
    assertThat(storage.getXmlContent()).isNull();
    assertThat(storage.getObjectKey()).startsWith("notas-fiscais/prod/").contains("ref-7");
    assertThat(bucket.get(storage.getObjectKey()))
        .isEqualTo("<nfe>áé</nfe>".getBytes(StandardCharsets.UTF_8));
    verify(xmlRepository).save(storage);
  }

  @Test
  void migraPdfDeExtratoParaOR2() {
    Statement statement = new Statement();
    statement.setFilePath(new byte[] {1, 2, 3});
    when(statementRepository.findLegacyBlobIds()).thenReturn(List.of(5L));
    when(statementRepository.findById(5L)).thenReturn(Optional.of(statement));

    var result = service.migrate(false);

    assertThat(result.statements()).isEqualTo(new LegacyStorageMigrationService.Counts(1, 1, 0));
    assertThat(statement.getFilePath()).isNull();
    assertThat(statement.getObjectKey()).startsWith("extratos/prod/").contains("legado-5");
    assertThat(bucket.get(statement.getObjectKey())).containsExactly(1, 2, 3);
  }

  @Test
  void verificacaoDivergenteDesfazOUploadEPreservaORegistro() {
    FiscalNoteXmlStorage storage = legacyXml("<nfe/>");
    when(xmlRepository.findLegacyXmlIds()).thenReturn(List.of(7L));
    when(xmlRepository.findById(7L)).thenReturn(Optional.of(storage));
    when(r2.download(anyString())).thenReturn(new byte[] {9, 9, 9});

    var result = service.migrate(false);

    assertThat(result.fiscalXml()).isEqualTo(new LegacyStorageMigrationService.Counts(1, 0, 1));
    assertThat(storage.getXmlContent()).isEqualTo("<nfe/>");
    assertThat(storage.getObjectKey()).isNull();
    ArgumentCaptor<String> key = ArgumentCaptor.forClass(String.class);
    verify(r2).delete(key.capture());
    assertThat(key.getValue()).startsWith("notas-fiscais/prod/");
    verify(xmlRepository, never()).save(any());
  }

  @Test
  void falhaNoUploadNaoApagaOConteudoLegadoEContinuaNosDemais() {
    FiscalNoteXmlStorage primeiro = legacyXml("<a/>");
    FiscalNoteXmlStorage segundo =
        FiscalNoteXmlStorage.builder().id(8L).ref("ref-8").xmlContent("<b/>").build();
    when(xmlRepository.findLegacyXmlIds()).thenReturn(List.of(7L, 8L));
    when(xmlRepository.findById(7L)).thenReturn(Optional.of(primeiro));
    when(xmlRepository.findById(8L)).thenReturn(Optional.of(segundo));
    when(r2.upload(any(), anyString(), anyString()))
        .thenAnswer(
            inv -> {
              String key = inv.getArgument(1);
              if (key.contains("ref-7")) {
                throw new StorageException("boom", new RuntimeException());
              }
              bucket.put(key, inv.getArgument(0));
              return key;
            });

    var result = service.migrate(false);

    assertThat(result.fiscalXml().failed()).isEqualTo(1);
    assertThat(result.fiscalXml().migrated()).isEqualTo(1);
    assertThat(primeiro.getXmlContent()).isEqualTo("<a/>");
    assertThat(segundo.getXmlContent()).isNull();
  }

  @Test
  void registroJaMigradoNaoEMaisMigrado() {
    FiscalNoteXmlStorage storage = legacyXml("<nfe/>");
    storage.setObjectKey("notas-fiscais/prod/2026/01/ref-7_x.xml");
    when(xmlRepository.findLegacyXmlIds()).thenReturn(List.of(7L));
    when(xmlRepository.findById(7L)).thenReturn(Optional.of(storage));

    var result = service.migrate(false);

    assertThat(result.fiscalXml().migrated()).isZero();
    verify(r2, never()).upload(any(), anyString(), anyString());
  }
}
