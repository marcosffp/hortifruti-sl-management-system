package com.hortifruti.sl.hortifruti.dto.operation;

import com.hortifruti.sl.hortifruti.model.operation.IdempotentOperationType;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;

/**
 * Registra o lote ANTES do primeiro envio: cada destinatário nasce {@code PENDING}. É o que permite
 * cancelar os ainda não processados e informar progresso real. Idempotente: repetir o registro com
 * os mesmos destinatários devolve o estado atual.
 */
public record RegisterOperationRequest(
    @NotBlank @Size(min = 16, max = 64) String operationId,
    @NotNull IdempotentOperationType type,
    @NotEmpty @Size(max = 500) List<@NotBlank @Size(max = 120) String> recipients) {}
