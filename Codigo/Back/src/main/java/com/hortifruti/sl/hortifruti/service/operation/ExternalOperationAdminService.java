package com.hortifruti.sl.hortifruti.service.operation;

import com.hortifruti.sl.hortifruti.dto.operation.ExternalOperationResponse;
import com.hortifruti.sl.hortifruti.exception.operation.ExternalOperationAdminException;
import com.hortifruti.sl.hortifruti.model.operation.ExternalOperation;
import com.hortifruti.sl.hortifruti.model.operation.ExternalOperationStatus;
import com.hortifruti.sl.hortifruti.model.operation.ExternalOperationType;
import com.hortifruti.sl.hortifruti.repository.operation.ExternalOperationRepository;
import com.hortifruti.sl.hortifruti.util.LogSanitizer;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;

/**
 * Casos de uso de gestão das operações externas (consulta, conciliação sob demanda, encerramento
 * manual). Não fala com sistema externo por conta própria: a conciliação sob demanda usa os mesmos
 * {@link ExternalOperationReconciler} (só GET). Controle de acesso fica no controller.
 */
@Slf4j
@Service
public class ExternalOperationAdminService {

  static final int MIN_NOTE_LENGTH = 10;

  private final ExternalOperationRepository repository;
  private final ExternalOperationService operations;
  private final Map<ExternalOperationType, ExternalOperationReconciler> reconcilers =
      new EnumMap<>(ExternalOperationType.class);

  public ExternalOperationAdminService(
      ExternalOperationRepository repository,
      ExternalOperationService operations,
      List<ExternalOperationReconciler> reconcilerList) {
    this.repository = repository;
    this.operations = operations;
    reconcilerList.forEach(r -> reconcilers.put(r.type(), r));
  }

  /** Resumo para o painel: quantas operações há em cada situação aberta. */
  public Map<ExternalOperationStatus, Long> summary() {
    Map<ExternalOperationStatus, Long> result = new EnumMap<>(ExternalOperationStatus.class);
    for (ExternalOperationStatus status : ExternalOperationStatus.values()) {
      result.put(status, repository.countByStatus(status));
    }
    return result;
  }

  public Page<ExternalOperationResponse> list(
      ExternalOperationStatus status,
      ExternalOperationType type,
      Long combinedScoreId,
      boolean onlyOpen,
      Pageable pageable) {
    Specification<ExternalOperation> spec = (r, q, cb) -> cb.conjunction();
    if (status != null) {
      spec = spec.and((r, q, cb) -> cb.equal(r.get("status"), status));
    } else if (onlyOpen) {
      spec = spec.and((r, q, cb) -> r.get("status").in(ExternalOperationStatus.open()));
    }
    if (type != null) {
      spec = spec.and((r, q, cb) -> cb.equal(r.get("operationType"), type));
    }
    if (combinedScoreId != null) {
      spec = spec.and((r, q, cb) -> cb.equal(r.get("combinedScoreId"), combinedScoreId));
    }
    return repository.findAll(spec, pageable).map(ExternalOperationResponse::from);
  }

  public ExternalOperationResponse get(Long id) {
    return ExternalOperationResponse.from(find(id));
  }

  /**
   * Conciliação sob demanda: consulta o sistema externo (GET) e conclui se houver desfecho.
   * Operação já encerrada é recusada. Falha da consulta não é erro: vira tentativa registrada.
   */
  public ExternalOperationResponse reconcileNow(Long id, String user) {
    ExternalOperation op = find(id);
    if (!op.getStatus().isOpen()) {
      throw ExternalOperationAdminException.conflict(
          "Operação " + id + " já está encerrada (" + op.getStatus() + ").");
    }
    ExternalOperationReconciler reconciler = reconcilers.get(op.getOperationType());
    if (reconciler == null) {
      throw ExternalOperationAdminException.unprocessable(
          "Não há conciliação para o tipo " + op.getOperationType() + ".");
    }
    log.info("[ExternalOperationAdmin] Conciliação sob demanda da operação {} por {}", id, user);
    try {
      reconciler.reconcile(op);
    } catch (Exception e) {
      operations.recordReconciliationAttempt(id, "Falha na conciliação: " + e.getMessage());
    }
    return get(id);
  }

  /**
   * Encerra manualmente uma operação SEM desfecho conhecido, atestando que o sistema externo NÃO a
   * executou. Efeito: libera nova emissão para o agrupamento. Exige justificativa e fica auditada
   * ({@code resolvedBy} + texto em {@code lastError}). Nunca aplicável a {@code EXTERNAL_CONFIRMED}
   * (o externo já executou) nem a operações encerradas.
   */
  public ExternalOperationResponse resolveAsNotExecuted(Long id, String user, String note) {
    if (note == null || note.trim().length() < MIN_NOTE_LENGTH) {
      throw ExternalOperationAdminException.invalidRequest(
          "Informe uma justificativa de pelo menos " + MIN_NOTE_LENGTH + " caracteres.");
    }
    ExternalOperation op = find(id);
    if (op.getStatus() != ExternalOperationStatus.STARTED
        && op.getStatus() != ExternalOperationStatus.UNKNOWN) {
      throw ExternalOperationAdminException.conflict(
          "Só operações STARTED ou UNKNOWN podem ser encerradas manualmente (atual: "
              + op.getStatus()
              + "). Operações confirmadas no sistema externo só se resolvem pela conciliação.");
    }
    op.resolveManuallyAsNotExecuted(user, note.trim());
    repository.save(op);
    log.warn(
        "[ExternalOperationAdmin] Operação {} ({} ref={}) ENCERRADA MANUALMENTE por {}: {}",
        LogSanitizer.safe(id),
        LogSanitizer.safe(op.getOperationType()),
        LogSanitizer.safe(op.getExternalRef()),
        LogSanitizer.safe(user),
        LogSanitizer.safe(note.trim()));
    return ExternalOperationResponse.from(op);
  }

  private ExternalOperation find(Long id) {
    return repository
        .findById(id)
        .orElseThrow(
            () ->
                ExternalOperationAdminException.notFound(
                    "Operação externa " + id + " não encontrada."));
  }
}
