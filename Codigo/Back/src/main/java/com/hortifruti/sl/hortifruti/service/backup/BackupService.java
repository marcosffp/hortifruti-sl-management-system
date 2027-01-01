package com.hortifruti.sl.hortifruti.service.backup;

import com.hortifruti.sl.hortifruti.dto.backup.BackupResponse;
import com.hortifruti.sl.hortifruti.exception.BackupException;
import com.hortifruti.sl.hortifruti.exception.InvalidRequestException;
import com.hortifruti.sl.hortifruti.service.backup.folders.GoogleFolderService;
import com.hortifruti.sl.hortifruti.service.scheduler.DatabaseStorageMonitorService;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.List;
import lombok.AllArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

@Slf4j
@Service
@AllArgsConstructor
public class BackupService {

  private final GoogleFolderService googleFolderService;

  private final CsvGeneratorService csvGeneratorService;
  private final BackupPathService backupPathService;
  private final DatabaseStorageMonitorService databaseStorageMonitorService;

  public BackupResponse performBackupForPeriod(LocalDateTime startDate, LocalDateTime endDate) {
    try {
      List<String> csvFiles = csvGeneratorService.generateCSVsForPeriod(startDate, endDate);

      for (String filePath : csvFiles) {
        String fileName = Paths.get(filePath).getFileName().toString();

        String folderId =
            backupPathService.getOrCreateBackupPath(
                "Backup", startDate.toLocalDate(), endDate.toLocalDate());

        googleFolderService.uploadFile(filePath, fileName, folderId);

        try {
          Files.delete(Paths.get(filePath));
        } catch (IOException e) {
          log.warn("Não foi possível deletar o arquivo temporário: {}", filePath, e);
        }
      }

      return new BackupResponse(
          "Backup para o período " + startDate + " a " + endDate + " concluído com sucesso.");
    } catch (BackupException e) {
      if (e.getMessage() != null && e.getMessage().startsWith("AUTHORIZATION_REQUIRED:")) {
        throw e;
      }
      throw new BackupException(
          "Erro ao executar o backup para o período: " + startDate + " a " + endDate, e);
    } catch (Exception e) {
      throw new BackupException(
          "Erro ao executar o backup para o período: " + startDate + " a " + endDate, e);
    }
  }

  public BackupResponse handleBackupRequest(String startDate, String endDate) {
    try {
      if (startDate != null && endDate != null) {

        String formattedStartDate = startDate.contains("T") ? startDate : startDate + "T00:00:00";
        String formattedEndDate = endDate.contains("T") ? endDate : endDate + "T23:59:59";

        LocalDateTime start = LocalDateTime.parse(formattedStartDate);
        LocalDateTime end = LocalDateTime.parse(formattedEndDate);

        return performBackupForPeriod(start, end);
      }
    } catch (DateTimeParseException e) {
      throw invalidPeriod(e);
    } catch (Exception e) {
      throw new BackupException("Erro ao processar a solicitação de backup.", e);
    }
    return new BackupResponse("Backup não realizado: parâmetros inválidos ou erro desconhecido.");
  }

  /** Data ilegível é entrada do cliente (400); a mensagem do parser não é repassada. */
  private static InvalidRequestException invalidPeriod(DateTimeParseException cause) {
    return new InvalidRequestException(
        "Período de backup inválido. Informe as datas no formato AAAA-MM-DD.", cause);
  }

  public BackupResponse handleBackupRequestWithAuthLink(String startDate, String endDate) {
    try {
      if (startDate != null && endDate != null) {

        String formattedStartDate = startDate.contains("T") ? startDate : startDate + "T00:00:00";
        String formattedEndDate = endDate.contains("T") ? endDate : endDate + "T23:59:59";

        LocalDateTime start = LocalDateTime.parse(formattedStartDate);
        LocalDateTime end = LocalDateTime.parse(formattedEndDate);

        return performBackupForPeriod(start, end);
      }
    } catch (BackupException e) {
      if (e.getMessage() != null && e.getMessage().startsWith("AUTHORIZATION_REQUIRED:")) {
        String authUrl = e.getMessage().substring("AUTHORIZATION_REQUIRED:".length());
        return new BackupResponse(authUrl);
      }
      throw e;
    } catch (DateTimeParseException e) {
      throw invalidPeriod(e);
    } catch (Exception e) {
      // A causa fica no log (BackupException.logStackTrace) e na cadeia de causas; o texto da
      // exceção original, que pode trazer SQL, caminhos ou dados internos, não vai ao cliente.
      throw new BackupException("Erro ao processar a solicitação de backup.", e);
    }
    return new BackupResponse("Backup não realizado: parâmetros inválidos ou erro desconhecido.");
  }

  public BigDecimal getDatabaseSizeInMB() {
    return databaseStorageMonitorService.getDatabaseSizeInMB();
  }

  public BigDecimal getMaxDatabaseSizeInMB() {
    return databaseStorageMonitorService.getMaxStorageInMB();
  }
}
