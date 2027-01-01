package com.hortifruti.sl.hortifruti.dto.notification;

import java.math.BigDecimal;

/** Resultado do envio do alerta de teste: tamanho real, limite configurado e % ocupado. */
public record StorageAlertTestResult(
    BigDecimal currentSizeMb, BigDecimal maxSizeMb, BigDecimal percentage, boolean overThreshold) {}
