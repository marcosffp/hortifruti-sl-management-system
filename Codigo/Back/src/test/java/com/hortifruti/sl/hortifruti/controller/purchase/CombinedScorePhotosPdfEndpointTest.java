package com.hortifruti.sl.hortifruti.controller.purchase;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.hortifruti.sl.hortifruti.service.purchase.combinedscore.CombinedScoreClientChangeService;
import com.hortifruti.sl.hortifruti.service.purchase.combinedscore.CombinedScorePhotoService;
import com.hortifruti.sl.hortifruti.service.purchase.combinedscore.CombinedScoreRecalculationService;
import com.hortifruti.sl.hortifruti.service.purchase.combinedscore.CombinedScoreService;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/**
 * Contrato HTTP de {@code GET /combined-scores/{id}/fotos/pdf}. Os valores esperados dos headers
 * foram capturados do {@code ResponseEntity} montado pelo SERVICE antes da Etapa 2.2 (agora é o
 * controller que o monta): precisam ser byte a byte os mesmos.
 */
class CombinedScorePhotosPdfEndpointTest {

  CombinedScorePhotoService photos = mock(CombinedScorePhotoService.class);
  MockMvc mvc =
      MockMvcBuilders.standaloneSetup(
              new CombinedScoreController(
                  mock(CombinedScoreService.class),
                  photos,
                  mock(CombinedScoreClientChangeService.class),
                  mock(CombinedScoreRecalculationService.class)))
          .build();

  @Test
  void devolveOPdfComOsMesmosHeadersDeAntes() throws Exception {
    when(photos.getStoredPhotosPdf(5L))
        .thenReturn(
            new CombinedScorePhotoService.StoredPhotosPdf(
                new byte[] {1, 2, 3}, "NOTINHAS_JOSE.pdf"));

    mvc.perform(get("/combined-scores/5/fotos/pdf"))
        .andExpect(status().isOk())
        .andExpect(header().string("Content-Type", "application/pdf"))
        .andExpect(
            header()
                .string(
                    "Content-Disposition",
                    "form-data; name=\"attachment\"; filename=\"NOTINHAS_JOSE.pdf\""))
        .andExpect(content().bytes(new byte[] {1, 2, 3}));
  }
}
