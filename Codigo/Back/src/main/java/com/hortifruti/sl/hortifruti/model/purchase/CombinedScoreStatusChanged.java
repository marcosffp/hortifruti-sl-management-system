package com.hortifruti.sl.hortifruti.model.purchase;

/**
 * Evento de domínio: o status de um {@link CombinedScore} mudou. Registrado pelos métodos de
 * domínio do agrupamento e publicado pelo Spring Data quando ele é salvo; o {@code
 * CombinedScoreStatusHistoryRecorder} grava o histórico na mesma transação. {@code from} é {@code
 * null} na criação do agrupamento.
 */
public record CombinedScoreStatusChanged(
    CombinedScore combinedScore, Status from, Status to, String reason) {}
