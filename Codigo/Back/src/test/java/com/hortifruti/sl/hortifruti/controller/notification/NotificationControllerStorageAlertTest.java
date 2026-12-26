package com.hortifruti.sl.hortifruti.controller.notification;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.hortifruti.sl.hortifruti.dto.notification.StorageAlertTestResult;
import com.hortifruti.sl.hortifruti.service.notification.BulkNotificationService;
import com.hortifruti.sl.hortifruti.service.notification.DatabaseStorageAlertService;
import com.hortifruti.sl.hortifruti.service.notification.NotificationService;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/**
 * Contrato HTTP de {@code POST /api/notifications/test/database-storage-alert} — envia o e-mail de
 * teste com o tamanho REAL e devolve o resumo — antes da Etapa 2.1-e. Autorização: matriz.
 */
class NotificationControllerStorageAlertTest {

  DatabaseStorageAlertService alert = mock(DatabaseStorageAlertService.class);
  MockMvc mvc =
      MockMvcBuilders.standaloneSetup(
              new NotificationController(
                  mock(NotificationService.class),
                  mock(
                      com.hortifruti.sl.hortifruti.service.notification.NotificationOperationService
                          .class),
                  mock(BulkNotificationService.class),
                  alert))
          .build();

  @Test
  void devolveOResumoDoServicoNasMesmasChavesDeAntes() throws Exception {
    when(alert.sendTestStorageAlert())
        .thenReturn(
            new StorageAlertTestResult(
                new BigDecimal("512"), new BigDecimal("1024"), new BigDecimal("50.0"), false));

    mvc.perform(post("/api/notifications/test/database-storage-alert"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.success").value(true))
        .andExpect(
            jsonPath("$.message")
                .value("Email de teste de alerta de armazenamento enviado com sucesso"))
        .andExpect(jsonPath("$.currentStoragePercentage").value("50.0%"))
        .andExpect(jsonPath("$.currentSize").value("512 MB"))
        .andExpect(jsonPath("$.maxSize").value("1024 MB"))
        .andExpect(jsonPath("$.isOverThreshold").value(false))
        .andExpect(jsonPath("$.timestamp").exists());

    verify(alert).sendTestStorageAlert();
  }
}
