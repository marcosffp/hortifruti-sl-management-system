package com.hortifruti.sl.hortifruti.dto.operation;

import jakarta.validation.constraints.NotNull;

/**
 * Justificativa obrigatória (mín. 10 caracteres, sem contar espaços nas pontas) para encerrar
 * manualmente uma operação. A presença é validada aqui; o tamanho mínimo é regra de auditoria e
 * continua em {@code ExternalOperationAdminService#resolveAsNotExecuted}, com o mesmo 400 e a mesma
 * mensagem de antes.
 */
public record ResolveOperationRequest(
    @NotNull(message = "Informe uma justificativa de pelo menos 10 caracteres.") String note) {}
