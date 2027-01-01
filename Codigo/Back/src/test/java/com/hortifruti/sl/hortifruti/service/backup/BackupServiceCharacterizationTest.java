package com.hortifruti.sl.hortifruti.service.backup;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.hortifruti.sl.hortifruti.dto.backup.BackupResponse;
import com.hortifruti.sl.hortifruti.exception.BackupException;
import com.hortifruti.sl.hortifruti.service.backup.folders.GoogleFolderService;
import com.hortifruti.sl.hortifruti.service.scheduler.DatabaseStorageMonitorService;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.InOrder;

/** Fluxo, mensagens e tratamento de falha do {@code BackupService} (antes da Etapa 2.1-e). */
class BackupServiceCharacterizationTest {

  GoogleFolderService folders = mock(GoogleFolderService.class);
  CsvGeneratorService csv = mock(CsvGeneratorService.class);
  BackupPathService paths = mock(BackupPathService.class);
  DatabaseStorageMonitorService monitor = mock(DatabaseStorageMonitorService.class);
  BackupService service = new BackupService(folders, csv, paths, monitor);

  LocalDateTime ini = LocalDateTime.of(2026, 1, 1, 0, 0);
  LocalDateTime fim = LocalDateTime.of(2026, 1, 31, 23, 59);

  @Test
  void sucessoGeraEnviaEApagaOArquivoTemporario(@TempDir Path tmp) throws Exception {
    Path f = Files.writeString(tmp.resolve("a.csv"), "x");
    when(csv.generateCSVsForPeriod(ini, fim)).thenReturn(List.of(f.toString()));
    when(paths.getOrCreateBackupPath(anyString(), any(), any())).thenReturn("pasta-1");

    BackupResponse r = service.performBackupForPeriod(ini, fim);

    assertThat(r.message())
        .isEqualTo("Backup para o período " + ini + " a " + fim + " concluído com sucesso.");
    InOrder o = inOrder(csv, paths, folders);
    o.verify(csv).generateCSVsForPeriod(ini, fim);
    o.verify(paths).getOrCreateBackupPath("Backup", ini.toLocalDate(), fim.toLocalDate());
    o.verify(folders).uploadFile(f.toString(), "a.csv", "pasta-1");
    assertThat(f).doesNotExist();
  }

  @Test
  void falhaDeBackupEEmbrulhadaComMensagemDoPeriodo() {
    BackupException causa = new BackupException("Erro ao gerar o arquivo CSV de compras.");
    when(csv.generateCSVsForPeriod(ini, fim)).thenThrow(causa);

    assertThatThrownBy(() -> service.performBackupForPeriod(ini, fim))
        .isInstanceOf(BackupException.class)
        .hasMessage("Erro ao executar o backup para o período: " + ini + " a " + fim)
        .hasCause(causa);
  }

  @Test
  void sentinelaDeAutorizacaoPassaSemEmbrulhar() {
    BackupException auth = new BackupException("AUTHORIZATION_REQUIRED:https://u");
    when(csv.generateCSVsForPeriod(ini, fim)).thenThrow(auth);

    assertThatThrownBy(() -> service.performBackupForPeriod(ini, fim)).isSameAs(auth);
  }

  @Test
  void outraExcecaoTambemViraBackupException() {
    when(csv.generateCSVsForPeriod(ini, fim)).thenThrow(new IllegalStateException("x"));

    assertThatThrownBy(() -> service.performBackupForPeriod(ini, fim))
        .isInstanceOf(BackupException.class)
        .hasMessageStartingWith("Erro ao executar o backup para o período: ");
  }

  @Test
  void comLinkDeAutorizacaoDevolveAUrlComoResposta() {
    when(csv.generateCSVsForPeriod(any(), any()))
        .thenThrow(new BackupException("AUTHORIZATION_REQUIRED:https://google/auth"));

    BackupResponse r = service.handleBackupRequestWithAuthLink("2026-01-01", "2026-01-31");

    assertThat(r.message()).isEqualTo("https://google/auth");
  }

  @Test
  void comLinkOutraBackupExceptionPropaga() {
    BackupException e = new BackupException("falhou");
    when(csv.generateCSVsForPeriod(any(), any())).thenThrow(e);

    assertThatThrownBy(() -> service.handleBackupRequestWithAuthLink("2026-01-01", "2026-01-31"))
        .hasMessage(
            "Erro ao executar o backup para o período: 2026-01-01T00:00 a 2026-01-31T23:59:59")
        .hasCause(e);
  }

  @Test
  void parametrosAusentesNaoFazemBackup() {
    assertThat(service.handleBackupRequestWithAuthLink(null, null).message())
        .isEqualTo("Backup não realizado: parâmetros inválidos ou erro desconhecido.");
    assertThat(service.handleBackupRequest("2026-01-01", null).message())
        .isEqualTo("Backup não realizado: parâmetros inválidos ou erro desconhecido.");
    verify(csv, never()).generateCSVsForPeriod(any(), any());
  }

  @Test
  void dataInvalidaViraEntradaInvalidaSemRepassarOTextoDoParser() {
    for (var chamada :
        java.util.List.<Runnable>of(
            () -> service.handleBackupRequest("nao-e-data", "2026-01-31"),
            () -> service.handleBackupRequestWithAuthLink("nao-e-data", "2026-01-31"))) {
      assertThatThrownBy(chamada::run)
          .isInstanceOf(com.hortifruti.sl.hortifruti.exception.InvalidRequestException.class)
          .hasMessage("Período de backup inválido. Informe as datas no formato AAAA-MM-DD.")
          .hasMessageNotContaining("nao-e-data")
          .hasMessageNotContaining("could not be parsed");
    }
  }

  @Test
  void falhaInesperadaNaoRepassaOTextoDaExcecaoOriginal() {
    when(csv.generateCSVsForPeriod(any(), any()))
        .thenThrow(new IllegalStateException("SELECT * FROM users /srv/app/secret.key"));

    assertThatThrownBy(() -> service.handleBackupRequestWithAuthLink("2026-01-01", "2026-01-31"))
        .isInstanceOf(BackupException.class)
        .satisfies(
            e -> {
              assertThat(e.getMessage()).doesNotContain("SELECT").doesNotContain("secret.key");
              assertThat(e).hasRootCauseMessage("SELECT * FROM users /srv/app/secret.key");
            });
  }

  @Test
  void tamanhoDoBancoDelegaAoMonitor() {
    when(monitor.getDatabaseSizeInMB()).thenReturn(new BigDecimal("12.5"));
    when(monitor.getMaxStorageInMB()).thenReturn(new BigDecimal("1024"));

    assertThat(service.getDatabaseSizeInMB()).isEqualByComparingTo("12.5");
    assertThat(service.getMaxDatabaseSizeInMB()).isEqualByComparingTo("1024");
  }
}
