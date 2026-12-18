package com.hortifruti.sl.hortifruti.service.purchase.combinedscore;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.hortifruti.sl.hortifruti.exception.storage.StorageException;
import com.hortifruti.sl.hortifruti.model.purchase.Purchase;
import com.hortifruti.sl.hortifruti.repository.purchase.ClientRepository;
import com.hortifruti.sl.hortifruti.repository.purchase.CombinedScoreRepository;
import com.hortifruti.sl.hortifruti.repository.purchase.PurchaseRepository;
import com.hortifruti.sl.hortifruti.service.storage.R2StorageService;
import com.hortifruti.sl.hortifruti.support.RecordingTransactionManager;
import java.lang.reflect.Method;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * AUD-010: o PDF de fotos (download das fotos + upload ao R2) roda DEPOIS do commit da transação de
 * criação/recálculo do agrupamento, e sua falha — inclusive StorageException do R2, que antes não
 * era capturada — não desfaz nada.
 */
class CombinedScorePhotoServiceAfterCommitTest {

  PurchaseRepository purchases = mock(PurchaseRepository.class);
  R2StorageService r2 = mock(R2StorageService.class);
  CombinedScorePhotoFileStorageService files = mock(CombinedScorePhotoFileStorageService.class);
  PurchasePhotosPdfGenerator pdf = mock(PurchasePhotosPdfGenerator.class);
  CombinedScorePhotoService service;
  RecordingTransactionManager tm = new RecordingTransactionManager();
  TransactionTemplate tx = new TransactionTemplate(tm);

  @BeforeEach
  void setUp() {
    service =
        new CombinedScorePhotoService(
            purchases,
            r2,
            files,
            pdf,
            mock(CombinedScoreRepository.class),
            mock(ClientRepository.class));
    Purchase p = new Purchase();
    p.setImagemR2Key("foto-1");
    when(purchases.findByCombinedScoreIdAndImagemR2KeyIsNotNull(1L)).thenReturn(List.of(p));
  }

  @Test
  @DisplayName("Dentro de uma transação, nada é lido/enviado antes do commit; depois dele, sim")
  void soDepoisDoCommit() throws Exception {
    when(r2.download("foto-1")).thenReturn(new byte[] {1});
    when(pdf.generate(org.mockito.ArgumentMatchers.anyList())).thenReturn(new byte[] {9});

    tx.executeWithoutResult(
        s -> {
          service.generatePhotosPdfIfNeededAfterCommit(1L);
          verifyNoInteractions(r2, files); // ainda DENTRO da transação: R2 não foi tocado
        });

    verify(r2).download("foto-1");
    verify(files).savePhotoFile(1L, new byte[] {9});
    assertThat(tm.events()).containsExactly("BEGIN", "COMMIT");
  }

  @Test
  @DisplayName("Falha do R2 (StorageException) no pós-commit NÃO desfaz a transação nem propaga")
  void falhaDoR2NaoDesfazACriacao() {
    when(r2.download("foto-1")).thenThrow(new StorageException("R2 fora"));

    assertThatCode(
            () -> tx.executeWithoutResult(s -> service.generatePhotosPdfIfNeededAfterCommit(1L)))
        .doesNotThrowAnyException();

    assertThat(tm.events())
        .containsExactly("BEGIN", "COMMIT"); // antes: UnexpectedRollback/ROLLBACK
  }

  @Test
  @DisplayName("Se a transação faz ROLLBACK, o PDF nunca é gerado")
  void rollbackNaoGeraPdf() {
    assertThatCode(
            () ->
                tx.executeWithoutResult(
                    s -> {
                      service.generatePhotosPdfIfNeededAfterCommit(1L);
                      s.setRollbackOnly();
                    }))
        .doesNotThrowAnyException();

    verifyNoInteractions(r2, files);
  }

  @Test
  @DisplayName("Recálculo: regeneração também só depois do commit")
  void recalculoSoDepoisDoCommit() throws Exception {
    when(r2.download("foto-1")).thenReturn(new byte[] {1});
    when(pdf.generate(org.mockito.ArgumentMatchers.anyList())).thenReturn(new byte[] {9});

    tx.executeWithoutResult(
        s -> {
          service.regeneratePhotosPdfAfterCommit(1L);
          verifyNoInteractions(r2, files);
        });

    verify(files).replacePhotoFile(1L, new byte[] {9});
  }

  @Test
  @DisplayName("Sem transação ativa executa na hora")
  void semTransacaoExecutaNaHora() throws Exception {
    when(r2.download("foto-1")).thenReturn(new byte[] {1});
    when(pdf.generate(org.mockito.ArgumentMatchers.anyList())).thenReturn(new byte[] {9});

    service.generatePhotosPdfIfNeededAfterCommit(1L);

    verify(files).savePhotoFile(1L, new byte[] {9});
  }

  @Test
  @DisplayName(
      "Os métodos do serviço de fotos e do armazenamento não são mais @Transactional em volta do R2")
  void semTransacaoEmVoltaDoR2() throws Exception {
    for (String nome : List.of("generatePhotosPdfIfNeeded", "regeneratePhotosPdf")) {
      Method m = CombinedScorePhotoService.class.getMethod(nome, Long.class);
      assertThat(
              m.isAnnotationPresent(org.springframework.transaction.annotation.Transactional.class))
          .as(nome)
          .isFalse();
    }
    for (String nome : List.of("savePhotoFile", "replacePhotoFile")) {
      Method m =
          CombinedScorePhotoFileStorageService.class.getMethod(nome, Long.class, byte[].class);
      assertThat(
              m.isAnnotationPresent(org.springframework.transaction.annotation.Transactional.class))
          .as(nome)
          .isFalse();
    }
  }
}
