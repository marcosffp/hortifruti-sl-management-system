package com.hortifruti.sl.hortifruti.controller.operation;

import com.hortifruti.sl.hortifruti.dto.operation.OperationStatusResponse;
import com.hortifruti.sl.hortifruti.dto.operation.RegisterOperationRequest;
import com.hortifruti.sl.hortifruti.model.AuthenticatedUser;
import com.hortifruti.sl.hortifruti.service.operation.IdempotentOperationService;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Operações idempotentes (envio de notificações, importação de extratos): registro do lote,
 * consulta de status e cancelamento. Consultar e cancelar NUNCA reenviam nada. Quem não é o dono
 * (nem gerente) recebe 404, igual a uma chave inexistente.
 */
@RestController
@RequestMapping("/api/operations")
@RequiredArgsConstructor
@io.swagger.v3.oas.annotations.tags.Tag(
    name = "Operações idempotentes",
    description = "Registro, consulta de status e cancelamento de operações com efeito externo")
public class OperationController {

  private final IdempotentOperationService operations;

  @Operation(
      summary = "Registrar um lote",
      description = "Cria a operação com um item PENDING por destinatário. Idempotente.")
  @PostMapping
  public ResponseEntity<OperationStatusResponse> register(
      @Valid @RequestBody RegisterOperationRequest request,
      @AuthenticationPrincipal AuthenticatedUser user) {
    return ResponseEntity.ok(
        operations.register(request.operationId(), request.type(), user, request.recipients()));
  }

  @Operation(
      summary = "Consultar o status de uma operação",
      description = "Estado persistido e resultado por destinatário. Não executa nenhum envio.")
  @GetMapping("/{operationId}")
  public ResponseEntity<OperationStatusResponse> status(
      @PathVariable String operationId, @AuthenticationPrincipal AuthenticatedUser user) {
    return ResponseEntity.ok(operations.status(operationId, user));
  }

  @Operation(
      summary = "Cancelar o que ainda não foi processado",
      description =
          "Cancela os destinatários PENDING. Os já enviados ou em processamento não são afetados. "
              + "409 se a operação já foi concluída.")
  @PostMapping("/{operationId}/cancel")
  public ResponseEntity<OperationStatusResponse> cancel(
      @PathVariable String operationId, @AuthenticationPrincipal AuthenticatedUser user) {
    return ResponseEntity.ok(operations.cancel(operationId, user));
  }
}
