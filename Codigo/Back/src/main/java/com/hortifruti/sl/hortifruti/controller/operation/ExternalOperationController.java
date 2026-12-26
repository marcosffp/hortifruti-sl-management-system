package com.hortifruti.sl.hortifruti.controller.operation;

import com.hortifruti.sl.hortifruti.dto.operation.ExternalOperationResponse;
import com.hortifruti.sl.hortifruti.dto.operation.ResolveOperationRequest;
import com.hortifruti.sl.hortifruti.model.operation.ExternalOperationStatus;
import com.hortifruti.sl.hortifruti.model.operation.ExternalOperationType;
import com.hortifruti.sl.hortifruti.service.operation.ExternalOperationAdminService;
import jakarta.validation.Valid;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

/**
 * Gestão das operações externas (NF-e/boleto): ver pendentes, incertas e confirmadas só no externo,
 * forçar conciliação e encerrar manualmente. <b>Somente MANAGER</b> — tanto no {@code
 * SecurityConfig} (por rota) quanto aqui (defesa em profundidade), porque encerrar manualmente
 * libera uma nova emissão fiscal/financeira.
 */
@RestController
@RequestMapping("/external-operations")
@RequiredArgsConstructor
@PreAuthorize("hasRole('MANAGER')")
public class ExternalOperationController {

  private static final int MAX_PAGE_SIZE = 100;

  private final ExternalOperationAdminService service;

  /** Quantidade por situação (STARTED, UNKNOWN, EXTERNAL_CONFIRMED, SUCCEEDED, FAILED). */
  @GetMapping("/summary")
  public ResponseEntity<Map<ExternalOperationStatus, Long>> summary() {
    return ResponseEntity.ok(service.summary());
  }

  /**
   * Lista (mais recentes primeiro). Sem filtros devolve só as ABERTAS (STARTED, UNKNOWN,
   * EXTERNAL_CONFIRMED); {@code onlyOpen=false} inclui as encerradas.
   */
  @GetMapping
  public ResponseEntity<Page<ExternalOperationResponse>> list(
      @RequestParam(required = false) ExternalOperationStatus status,
      @RequestParam(required = false) ExternalOperationType type,
      @RequestParam(required = false) Long combinedScoreId,
      @RequestParam(defaultValue = "true") boolean onlyOpen,
      @RequestParam(defaultValue = "0") int page,
      @RequestParam(defaultValue = "20") int size) {
    int safeSize = Math.min(Math.max(size, 1), MAX_PAGE_SIZE);
    return ResponseEntity.ok(
        service.list(
            status,
            type,
            combinedScoreId,
            onlyOpen,
            PageRequest.of(Math.max(page, 0), safeSize, Sort.by(Sort.Direction.DESC, "id"))));
  }

  @GetMapping("/{id}")
  public ResponseEntity<ExternalOperationResponse> get(@PathVariable Long id) {
    return ResponseEntity.ok(service.get(id));
  }

  /** Consulta o sistema externo agora (só GET) e conclui a operação se houver desfecho. */
  @PostMapping("/{id}/reconcile")
  public ResponseEntity<ExternalOperationResponse> reconcile(
      @PathVariable Long id, Authentication authentication) {
    return ResponseEntity.ok(service.reconcileNow(id, authentication.getName()));
  }

  /**
   * Encerra manualmente (STARTED/UNKNOWN) atestando que o sistema externo NÃO executou a operação;
   * libera nova emissão. Exige justificativa; fica auditada.
   */
  @PostMapping("/{id}/resolve-not-executed")
  public ResponseEntity<ExternalOperationResponse> resolveNotExecuted(
      @PathVariable Long id,
      @Valid @RequestBody ResolveOperationRequest request,
      Authentication authentication) {
    return ResponseEntity.ok(
        service.resolveAsNotExecuted(id, authentication.getName(), request.note()));
  }
}
