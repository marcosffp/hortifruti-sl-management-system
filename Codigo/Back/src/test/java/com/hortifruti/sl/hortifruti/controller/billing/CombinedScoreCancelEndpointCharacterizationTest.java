package com.hortifruti.sl.hortifruti.controller.billing;

import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.hortifruti.sl.hortifruti.exception.GlobalExceptionHandler;
import com.hortifruti.sl.hortifruti.exception.purchase.CombinedScoreException;
import com.hortifruti.sl.hortifruti.service.billing.CombinedScoreCancellationService;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/**
 * Contrato HTTP de {@code DELETE /combined-scores/{id}} (JSON, status e mensagens) com o {@link
 * GlobalExceptionHandler} real. Escrito ANTES da Etapa 2.1-c contra o {@code
 * CombinedScoreController} e mantido sem mudar asserções depois que o endpoint passou para {@code
 * CombinedScoreCancellationController} (só mudou o controller instanciado); a autorização é coberta
 * por {@code AuthorizationMatrixCharacterizationTest}.
 */
class CombinedScoreCancelEndpointCharacterizationTest {

  CombinedScoreCancellationService cancellation = mock(CombinedScoreCancellationService.class);

  MockMvc mvc =
      MockMvcBuilders.standaloneSetup(new CombinedScoreCancellationController(cancellation))
          .setControllerAdvice(new GlobalExceptionHandler())
          .build();

  @Test
  void sucessoDevolve200ComMensagem() throws Exception {
    mvc.perform(delete("/combined-scores/7"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.message").value("Agrupamento cancelado com sucesso."));
    verify(cancellation).cancelGrouping(7L);
  }

  @Test
  void falhaDeNegocioDevolve400ComTituloEMensagem() throws Exception {
    doThrow(new CombinedScoreException("Não é possível cancelar: x"))
        .when(cancellation)
        .cancelGrouping(8L);

    mvc.perform(delete("/combined-scores/8"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.message").value("Não é possível cancelar: x"));
  }
}
