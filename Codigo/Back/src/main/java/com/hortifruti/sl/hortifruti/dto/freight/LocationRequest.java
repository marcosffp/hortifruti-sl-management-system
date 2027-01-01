package com.hortifruti.sl.hortifruti.dto.freight;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;

public record LocationRequest(
    @NotNull(message = "A origem é obrigatória.") @Valid Location origin,
    @NotNull(message = "O destino é obrigatório.") @Valid Location destination) {}
