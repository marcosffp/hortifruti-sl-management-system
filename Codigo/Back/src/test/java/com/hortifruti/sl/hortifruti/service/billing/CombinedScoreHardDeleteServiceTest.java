package com.hortifruti.sl.hortifruti.service.billing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.hortifruti.sl.hortifruti.exception.purchase.CombinedScoreException;
import com.hortifruti.sl.hortifruti.model.purchase.CombinedScore;
import com.hortifruti.sl.hortifruti.model.purchase.CombinedScorePhotoFile;
import com.hortifruti.sl.hortifruti.model.purchase.Status;
import com.hortifruti.sl.hortifruti.repository.purchase.CombinedScorePhotoFileRepository;
import com.hortifruti.sl.hortifruti.repository.purchase.CombinedScoreRepository;
import com.hortifruti.sl.hortifruti.repository.purchase.PurchaseRepository;
import com.hortifruti.sl.hortifruti.service.billet.BilletFileStorageService;
import com.hortifruti.sl.hortifruti.service.purchase.combinedscore.CombinedScoreService;
import com.hortifruti.sl.hortifruti.service.storage.R2StorageService;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/** Caracteriza a exclusão/cancelamento local de agrupamento (antes da Etapa 2.1-c). */
@ExtendWith(MockitoExtension.class)
class CombinedScoreHardDeleteServiceTest {

  @Mock CombinedScoreService combinedScoreService;
  @Mock CombinedScoreRepository combinedScoreRepository;
  @Mock BilletFileStorageService billetFiles;
  @Mock CombinedScorePhotoFileRepository photoFileRepository;
  @Mock PurchaseRepository purchaseRepository;
  @Mock R2StorageService r2;
  @InjectMocks CombinedScoreHardDeleteService service;

  private static CombinedScore.CombinedScoreBuilder base() {
    return CombinedScore.builder().id(10L).status(Status.PENDENTE);
  }

  @Test
  @DisplayName(
      "hadDocument: cada sinal isolado conta (flags, ref, nosso/seu número, arquivo de boleto)")
  void hadDocumentSinais() {
    when(billetFiles.hasAnyFile(10L)).thenReturn(false);
    assertThat(service.hadDocument(base().build())).isFalse();
    assertThat(service.hadDocument(base().hasInvoice(true).build())).isTrue();
    assertThat(service.hadDocument(base().hasBillet(true).build())).isTrue();
    assertThat(service.hadDocument(base().invoiceRef("r").build())).isTrue();
    assertThat(service.hadDocument(base().ourNumberSicoob("n").build())).isTrue();
    assertThat(service.hadDocument(base().yourNumber("s").build())).isTrue();
    assertThat(service.hadDocument(base().invoiceRef("  ").build())).isFalse();

    when(billetFiles.hasAnyFile(10L)).thenReturn(true);
    assertThat(service.hadDocument(base().build())).isTrue();
  }

  @Test
  @DisplayName("cancelLogically: marca CANCELADO e salva; recusa PAGO e documentos ativos")
  void cancelLogically() {
    CombinedScore ok = base().build();
    when(combinedScoreService.findByIdForUpdate(10L)).thenReturn(ok);
    service.cancelLogically(10L);
    assertThat(ok.getStatus()).isEqualTo(Status.CANCELADO);
    verify(combinedScoreRepository).save(ok);

    when(combinedScoreService.findByIdForUpdate(11L))
        .thenReturn(base().id(11L).status(Status.PAGO).build());
    assertThatThrownBy(() -> service.cancelLogically(11L))
        .isInstanceOf(CombinedScoreException.class)
        .hasMessageContaining("pagamento deste agrupamento já foi confirmado");

    when(combinedScoreService.findByIdForUpdate(12L))
        .thenReturn(base().id(12L).hasBillet(true).build());
    assertThatThrownBy(() -> service.cancelLogically(12L))
        .isInstanceOf(CombinedScoreException.class)
        .hasMessageContaining("ainda há nota fiscal ou boleto ativos");
  }

  @Test
  @DisplayName(
      "hardDeleteLocally: remove objetos do R2 e linhas dos arquivos, desvincula compras e só então apaga o agrupamento")
  void hardDelete() {
    CombinedScore cs = base().build();
    CombinedScorePhotoFile pf =
        CombinedScorePhotoFile.builder().combinedScoreId(10L).objectKey("fotos/k2").build();
    when(combinedScoreService.findByIdForUpdate(10L)).thenReturn(cs);
    when(photoFileRepository.findByCombinedScoreId(10L)).thenReturn(List.of(pf));

    service.hardDeleteLocally(10L);

    InOrder o =
        inOrder(r2, billetFiles, photoFileRepository, purchaseRepository, combinedScoreRepository);
    o.verify(billetFiles).deleteAllFiles(10L);
    o.verify(r2).delete("fotos/k2");
    o.verify(photoFileRepository).deleteAll(List.of(pf));
    o.verify(purchaseRepository).clearCombinedScoreId(10L);
    o.verify(combinedScoreRepository).delete(cs);
  }

  @Test
  @DisplayName(
      "hardDeleteLocally: falha do R2 ao remover foto NÃO aborta a exclusão (objeto órfão é logado)")
  void r2FalhaNaoAborta() {
    CombinedScore cs = base().build();
    CombinedScorePhotoFile pf =
        CombinedScorePhotoFile.builder().combinedScoreId(10L).objectKey("fotos/k2").build();
    when(combinedScoreService.findByIdForUpdate(10L)).thenReturn(cs);
    when(photoFileRepository.findByCombinedScoreId(10L)).thenReturn(List.of(pf));
    doThrow(new RuntimeException("r2 fora")).when(r2).delete("fotos/k2");

    service.hardDeleteLocally(10L);

    verify(photoFileRepository).deleteAll(List.of(pf));
    verify(combinedScoreRepository).delete(cs);
  }

  @Test
  @DisplayName("hardDeleteLocally: recusa PAGO e documento ativo sem apagar nada")
  void hardDeleteRecusas() {
    when(combinedScoreService.findByIdForUpdate(11L))
        .thenReturn(base().id(11L).status(Status.PAGO).build());
    assertThatThrownBy(() -> service.hardDeleteLocally(11L))
        .isInstanceOf(CombinedScoreException.class)
        .hasMessageContaining("pagamento deste agrupamento já foi confirmado");

    when(combinedScoreService.findByIdForUpdate(12L))
        .thenReturn(base().id(12L).hasInvoice(true).build());
    assertThatThrownBy(() -> service.hardDeleteLocally(12L))
        .isInstanceOf(CombinedScoreException.class)
        .hasMessageContaining(
            "Não é possível excluir o agrupamento: ainda há nota fiscal ou boleto");

    verify(combinedScoreRepository, never()).delete(any());
    verify(purchaseRepository, never()).clearCombinedScoreId(any());
  }
}
