package com.hortifruti.sl.hortifruti.dto.purchase.combinedscore;

import jakarta.validation.constraints.NotNull;

public record ChangeCombinedScoreClientRequest(
    @NotNull(message = "O ID do novo cliente é obrigatório") Long newClientId) {}
