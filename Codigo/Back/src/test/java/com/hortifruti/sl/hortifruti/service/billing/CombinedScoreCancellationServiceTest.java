package com.hortifruti.sl.hortifruti.service.billing;

import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.hortifruti.sl.hortifruti.model.purchase.CombinedScore;
import com.hortifruti.sl.hortifruti.model.purchase.Status;
import com.hortifruti.sl.hortifruti.service.billet.BilletService;
import com.hortifruti.sl.hortifruti.service.invoice.InvoiceService;
import com.hortifruti.sl.hortifruti.service.purchase.combinedscore.CombinedScoreService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class CombinedScoreCancellationServiceTest {

  @Mock private CombinedScoreService combinedScoreService;
  @Mock private InvoiceService invoiceService;
  @Mock private BilletService billetService;
  @Mock private CombinedScoreHardDeleteService hardDeleteService;

  @InjectMocks private CombinedScoreCancellationService service;

  @Test
  void semDocumentoApagaELiberaCompras() {
    CombinedScore cs = CombinedScore.builder().id(1L).status(Status.PENDENTE).build();
    when(combinedScoreService.findById(1L)).thenReturn(cs);
    when(hardDeleteService.hadDocument(cs)).thenReturn(false);

    service.cancelGrouping(1L);

    verify(hardDeleteService).hardDeleteLocally(1L);
    verify(hardDeleteService, never()).cancelLogically(anyLong());
  }

  @Test
  void comDocumentoMesmoCanceladoMantemLinhaEPrendeCompras() {
    // NF já cancelada: hasInvoice=false, mas invoiceRef preenchido => "teve documento".
    CombinedScore cs =
        CombinedScore.builder()
            .id(2L)
            .status(Status.CANCELADO)
            .hasInvoice(false)
            .invoiceRef("ref-123")
            .build();
    when(combinedScoreService.findById(2L)).thenReturn(cs);
    when(hardDeleteService.hadDocument(cs)).thenReturn(true);

    service.cancelGrouping(2L);

    verify(hardDeleteService).cancelLogically(2L);
    verify(hardDeleteService, never()).hardDeleteLocally(anyLong());
  }
}
