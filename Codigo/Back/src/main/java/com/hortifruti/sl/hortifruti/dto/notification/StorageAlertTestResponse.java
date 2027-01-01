package com.hortifruti.sl.hortifruti.dto.notification;

import com.hortifruti.sl.hortifruti.util.BrazilTime;
import java.time.LocalDateTime;

/**
 * Resposta de {@code POST /api/notifications/test/database-storage-alert} (mesmas chaves de antes).
 */
public record StorageAlertTestResponse(
    boolean success,
    String message,
    LocalDateTime timestamp,
    String currentStoragePercentage,
    String currentSize,
    String maxSize,
    boolean isOverThreshold) {

  public static StorageAlertTestResponse from(StorageAlertTestResult result) {
    return new StorageAlertTestResponse(
        true,
        "Email de teste de alerta de armazenamento enviado com sucesso",
        BrazilTime.now(),
        result.percentage() + "%",
        result.currentSizeMb() + " MB",
        result.maxSizeMb() + " MB",
        result.overThreshold());
  }
}
