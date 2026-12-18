package com.hortifruti.sl.hortifruti.service.purchase.nota;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hortifruti.sl.hortifruti.dto.purchase.ManualPurchaseRequest;
import com.hortifruti.sl.hortifruti.dto.purchase.PurchaseResponse;
import com.hortifruti.sl.hortifruti.mapper.purchase.PurchaseMapper;
import com.hortifruti.sl.hortifruti.model.purchase.CapturaNotaPendente;
import com.hortifruti.sl.hortifruti.model.purchase.Client;
import com.hortifruti.sl.hortifruti.model.purchase.Purchase;
import com.hortifruti.sl.hortifruti.model.purchase.StatusCaptura;
import com.hortifruti.sl.hortifruti.repository.purchase.CapturaNotaPendenteRepository;
import com.hortifruti.sl.hortifruti.repository.purchase.PurchaseRepository;
import com.hortifruti.sl.hortifruti.service.purchase.PurchaseService;
import com.hortifruti.sl.hortifruti.service.storage.R2StorageService;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Fronteira R2 × transação de {@code confirmarComoCompra} (Etapa 2.6). A transação é simulada com
 * as sincronizações reais do Spring: o teste decide se "houve commit" chamando {@code afterCommit},
 * o que prova EM QUE MOMENTO o R2 é tocado.
 */
class CapturaNotaPendenteConfirmacaoR2Test {

  CapturaNotaPendenteRepository capturas = mock(CapturaNotaPendenteRepository.class);
  R2StorageService r2 = mock(R2StorageService.class);
  PurchaseService purchaseService = mock(PurchaseService.class);
  PurchaseRepository purchases = mock(PurchaseRepository.class);
  PurchaseMapper mapper = mock(PurchaseMapper.class);
  CapturaNotaPendenteService service;
  CapturaNotaPendente captura;
  Purchase purchase = mock(Purchase.class);
  Client client = mock(Client.class);

  @BeforeEach
  void preparar() {
    service =
        new CapturaNotaPendenteService(
            capturas,
            mock(NotaUploadService.class),
            r2,
            mock(CapturaExtracaoAsyncService.class),
            new ObjectMapper(),
            purchaseService,
            purchases,
            mapper);
    captura = new CapturaNotaPendente();
    captura.setId(1L);
    captura.setR2Key("capturas/prod/foto-1.jpg");
    captura.setStatus(StatusCaptura.PRONTA);
    when(capturas.findByIdAndUsuarioId(1L, 7L)).thenReturn(Optional.of(captura));
    when(capturas.findByR2Key("capturas/prod/foto-1.jpg")).thenReturn(List.of(captura));
    when(purchaseService.createManualPurchase(any())).thenReturn(purchase);
    when(purchase.getClient()).thenReturn(client);
    when(client.isRequiresPurchaseProof()).thenReturn(false);
    when(purchases.existsByImagemR2Key(any())).thenReturn(false);
    when(mapper.toResponse(purchase)).thenReturn(mock(PurchaseResponse.class));
    TransactionSynchronizationManager.initSynchronization();
  }

  @AfterEach
  void limpar() {
    if (TransactionSynchronizationManager.isSynchronizationActive()) {
      TransactionSynchronizationManager.clearSynchronization();
    }
  }

  private void commit() {
    for (TransactionSynchronization s : TransactionSynchronizationManager.getSynchronizations()) {
      s.afterCommit();
    }
  }

  private PurchaseResponse confirmar() {
    return service.confirmarComoCompra(1L, 7L, mock(ManualPurchaseRequest.class));
  }

  @Test
  void naoApagaAntesDoCommitEApagaDepois() {
    confirmar();

    verify(r2, never()).delete(any());
    assertThat(captura.getStatus()).isEqualTo(StatusCaptura.CONFIRMADA);

    commit();

    verify(r2).delete("capturas/prod/foto-1.jpg");
  }

  @Test
  void rollbackDaConfirmacaoNuncaApagaAFoto() {
    confirmar();
    // sem commit: nenhuma afterCommit é disparada
    verify(r2, never()).delete(any());
  }

  @Test
  void falhaDoR2AposCommitNaoDesfazAConfirmacaoNemPropaga() {
    doThrow(new RuntimeException("r2 fora")).when(r2).delete(any());

    PurchaseResponse resposta = confirmar();
    commit(); // não lança

    assertThat(resposta).isNotNull();
    assertThat(captura.getStatus()).isEqualTo(StatusCaptura.CONFIRMADA);
    verify(r2, times(1)).delete("capturas/prod/foto-1.jpg"); // tentou; o log guarda a chave
  }

  @Test
  void revalidaNoMomentoDoDeleteEPreservaFotoQuePassouAPrecisarDela() {
    confirmar();
    // entre a decisão e o commit, outra nota da mesma foto voltou a ficar pendente
    CapturaNotaPendente irma = new CapturaNotaPendente();
    irma.setId(2L);
    irma.setR2Key("capturas/prod/foto-1.jpg");
    irma.setStatus(StatusCaptura.PRONTA);
    when(capturas.findByR2Key("capturas/prod/foto-1.jpg")).thenReturn(List.of(captura, irma));

    commit();

    verify(r2, never()).delete(any());
  }

  @Test
  void naoApagaFotoReferenciadaPorOutraCompra() {
    when(purchases.existsByImagemR2Key("capturas/prod/foto-1.jpg")).thenReturn(true);

    confirmar();
    commit();

    verify(r2, never()).delete(any());
  }

  @Test
  void clienteQueExigeComprovanteAnexaAChaveEMantemAFoto() {
    when(client.isRequiresPurchaseProof()).thenReturn(true);

    confirmar();
    commit();

    verify(purchase).setImagemR2Key("capturas/prod/foto-1.jpg");
    verify(purchases).save(purchase);
    verify(r2, never()).delete(any());
  }

  @Test
  void semTransacaoAtivaApagaNaHoraComAMesmaRevalidacao() {
    TransactionSynchronizationManager.clearSynchronization();

    confirmar();

    verify(r2).delete("capturas/prod/foto-1.jpg");
  }
}
