package com.hortifruti.sl.hortifruti.service.purchase.combinedscore;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.hortifruti.sl.hortifruti.exception.storage.StorageNotFoundException;
import com.hortifruti.sl.hortifruti.model.purchase.Client;
import com.hortifruti.sl.hortifruti.model.purchase.CombinedScore;
import com.hortifruti.sl.hortifruti.repository.purchase.ClientRepository;
import com.hortifruti.sl.hortifruti.repository.purchase.CombinedScoreRepository;
import com.hortifruti.sl.hortifruti.repository.purchase.PurchaseRepository;
import com.hortifruti.sl.hortifruti.service.storage.R2StorageService;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/**
 * Download do PDF de fotos do agrupamento: bytes, tipo, nome do arquivo e a geração sob demanda.
 * Escrito antes da Etapa 2.2, quando o service devolvia {@code ResponseEntity}; os valores de bytes
 * e nome do arquivo são os mesmos de antes. O contrato HTTP (Content-Type/Content-Disposition)
 * passou a ser verificado em {@code CombinedScoreController...PhotosPdfTest}.
 */
class CombinedScorePhotoServiceDownloadTest {

  PurchaseRepository purchases = mock(PurchaseRepository.class);
  CombinedScorePhotoFileStorageService files = mock(CombinedScorePhotoFileStorageService.class);
  CombinedScoreRepository scores = mock(CombinedScoreRepository.class);
  ClientRepository clients = mock(ClientRepository.class);
  CombinedScorePhotoService service =
      new CombinedScorePhotoService(
          purchases,
          mock(R2StorageService.class),
          files,
          mock(PurchasePhotosPdfGenerator.class),
          scores,
          clients);

  private void cliente(String nome) {
    when(scores.findById(5L))
        .thenReturn(Optional.of(CombinedScore.builder().id(5L).clientId(10L).build()));
    when(clients.findById(10L))
        .thenReturn(Optional.of(Client.builder().id(10L).clientName(nome).build()));
  }

  @Test
  void devolveOPdfArmazenadoComNomeDoClienteNormalizado() {
    byte[] pdf = {1, 2, 3};
    when(files.getPhotoFileContent(5L)).thenReturn(pdf);
    cliente("  José Álvares da Silva ");

    var r = service.getStoredPhotosPdf(5L);

    assertThat(r.content()).isEqualTo(pdf);
    assertThat(r.fileName()).isEqualTo("NOTINHAS_JOSE.pdf");
  }

  @Test
  void semNomeDeClienteUsaOIdDoAgrupamento() {
    when(files.getPhotoFileContent(5L)).thenReturn(new byte[] {9});
    when(scores.findById(5L)).thenReturn(Optional.empty());

    var r = service.getStoredPhotosPdf(5L);

    assertThat(r.fileName()).isEqualTo("NOTINHAS_5.pdf");
  }

  @Test
  void quandoNaoHaPdfTentaGerarNaHoraELeDeNovo() {
    byte[] pdf = {7};
    when(files.getPhotoFileContent(5L))
        .thenThrow(new StorageNotFoundException("x"))
        .thenReturn(pdf);
    when(purchases.findByCombinedScoreIdAndImagemR2KeyIsNotNull(5L)).thenReturn(List.of());
    when(scores.findById(5L)).thenReturn(Optional.empty());

    assertThat(service.getStoredPhotosPdf(5L).content()).isEqualTo(pdf);
  }

  @Test
  void seAindaNaoExisteDepoisDeGerarPropagaOErro() {
    when(files.getPhotoFileContent(5L)).thenThrow(new StorageNotFoundException("x"));
    when(purchases.findByCombinedScoreIdAndImagemR2KeyIsNotNull(5L)).thenReturn(List.of());

    assertThatThrownBy(() -> service.getStoredPhotosPdf(5L))
        .isInstanceOf(StorageNotFoundException.class);
  }
}
