package com.hortifruti.sl.hortifruti.service.billet;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.hortifruti.sl.hortifruti.model.billet.BilletFile;
import com.hortifruti.sl.hortifruti.repository.billet.BilletFileRepository;
import com.hortifruti.sl.hortifruti.service.storage.R2StorageService;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/**
 * Limpeza de arquivos de boleto na exclusão de agrupamento (Etapa 2.1-c): esta lógica estava em
 * {@code CombinedScoreHardDeleteService} (purchase) e passou para o domínio {@code billet}.
 */
@ExtendWith(MockitoExtension.class)
class BilletFileStorageServiceCleanupTest {

  @Mock R2StorageService r2;
  @Mock BilletFileRepository repo;
  @InjectMocks BilletFileStorageService service;

  @Test
  void hasAnyFileConsultaORepositorio() {
    when(repo.existsByCombinedScoreId(1L)).thenReturn(true);
    when(repo.existsByCombinedScoreId(2L)).thenReturn(false);
    assertThat(service.hasAnyFile(1L)).isTrue();
    assertThat(service.hasAnyFile(2L)).isFalse();
  }

  @Test
  void deleteAllFilesRemoveObjetoNoR2ELinhaDeCadaArquivo() {
    BilletFile a = BilletFile.builder().combinedScoreId(1L).objectKey("boletos/a").build();
    BilletFile b = BilletFile.builder().combinedScoreId(1L).objectKey("boletos/b").build();
    when(repo.findByCombinedScoreId(1L)).thenReturn(List.of(a, b));

    service.deleteAllFiles(1L);

    InOrder o = inOrder(r2, repo);
    o.verify(r2).delete("boletos/a");
    o.verify(r2).delete("boletos/b");
    o.verify(repo).deleteAll(List.of(a, b));
  }

  @Test
  void falhaDoR2NaoAbortaEALinhaEhRemovida() {
    BilletFile a = BilletFile.builder().combinedScoreId(1L).objectKey("boletos/a").build();
    when(repo.findByCombinedScoreId(1L)).thenReturn(List.of(a));
    doThrow(new RuntimeException("r2 fora")).when(r2).delete("boletos/a");

    service.deleteAllFiles(1L);

    verify(repo).deleteAll(List.of(a));
  }

  @Test
  void chaveVaziaNaoChamaOR2() {
    BilletFile a = BilletFile.builder().combinedScoreId(1L).objectKey(" ").build();
    when(repo.findByCombinedScoreId(1L)).thenReturn(List.of(a));

    service.deleteAllFiles(1L);

    verify(r2, never()).delete(org.mockito.ArgumentMatchers.anyString());
    verify(repo).deleteAll(List.of(a));
  }
}
