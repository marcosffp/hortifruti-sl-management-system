package com.hortifruti.sl.hortifruti.controller.backup;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.hortifruti.sl.hortifruti.dto.backup.BackupResponse;
import com.hortifruti.sl.hortifruti.exception.BackupException;
import com.hortifruti.sl.hortifruti.exception.GlobalExceptionHandler;
import com.hortifruti.sl.hortifruti.exception.InvalidRequestException;
import com.hortifruti.sl.hortifruti.service.backup.BackupService;
import com.hortifruti.sl.hortifruti.service.backup.oauth.GoogleOAuthService;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/** Contrato HTTP de {@code /backup} (JSON e status). Autorização: ver a matriz de autorização. */
class BackupControllerCharacterizationTest {

  BackupService backup = mock(BackupService.class);
  MockMvc mvc =
      MockMvcBuilders.standaloneSetup(new BackupController(backup, mock(GoogleOAuthService.class)))
          .setControllerAdvice(new GlobalExceptionHandler())
          .build();

  @Test
  void backupDevolve200ComAMensagemDoServico() throws Exception {
    when(backup.handleBackupRequestWithAuthLink("2026-01-01", "2026-01-31"))
        .thenReturn(new BackupResponse("ok"));

    mvc.perform(post("/backup").param("startDate", "2026-01-01").param("endDate", "2026-01-31"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.message").value("ok"));
  }

  @Test
  void falhaConhecidaViraErro500NoFormatoPadraoComAMensagemCurada() throws Exception {
    when(backup.handleBackupRequestWithAuthLink(any(), any()))
        .thenThrow(new BackupException("Erro ao executar o backup"));

    mvc.perform(post("/backup"))
        .andExpect(status().isInternalServerError())
        .andExpect(jsonPath("$.error").value("Erro de Backup"))
        .andExpect(jsonPath("$.message").value("Erro ao executar o backup"))
        .andExpect(jsonPath("$.timestamp").exists());
  }

  @Test
  void falhaInesperadaNaoVazaATextoDaExcecao() throws Exception {
    when(backup.handleBackupRequestWithAuthLink(any(), any()))
        .thenThrow(
            new IllegalStateException(
                "could not execute statement [SELECT * FROM users] /srv/app/credentials.json"));

    mvc.perform(post("/backup"))
        .andExpect(status().isInternalServerError())
        .andExpect(jsonPath("$.error").value("Erro interno do servidor"))
        .andExpect(content().string(not(containsString("SELECT"))))
        .andExpect(content().string(not(containsString("credentials.json"))))
        .andExpect(content().string(not(containsString("Erro:"))));
  }

  @Test
  void periodoInvalidoE400NoFormatoPadrao() throws Exception {
    when(backup.handleBackupRequestWithAuthLink(any(), any()))
        .thenThrow(
            new InvalidRequestException(
                "Período de backup inválido. Informe as datas no formato AAAA-MM-DD."));

    mvc.perform(post("/backup").param("startDate", "x").param("endDate", "y"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error").value("Erro de validação"))
        .andExpect(
            jsonPath("$.message")
                .value("Período de backup inválido. Informe as datas no formato AAAA-MM-DD."));
  }

  @Test
  void sentinelaDeAutorizacaoContinuaSendoRespostaDeSucessoComAUrl() throws Exception {
    when(backup.handleBackupRequestWithAuthLink(any(), any()))
        .thenReturn(new BackupResponse("https://accounts.google.com/o/oauth2/auth?x=1"));

    mvc.perform(post("/backup"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.message").value("https://accounts.google.com/o/oauth2/auth?x=1"));
  }

  @Test
  void storageDevolveTamanhoSobreMaximo() throws Exception {
    when(backup.getDatabaseSizeInMB()).thenReturn(new BigDecimal("12.50"));
    when(backup.getMaxDatabaseSizeInMB()).thenReturn(new BigDecimal("1024"));

    mvc.perform(get("/backup/storage"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.message").value("12.50/1024 MB"));
  }
}
