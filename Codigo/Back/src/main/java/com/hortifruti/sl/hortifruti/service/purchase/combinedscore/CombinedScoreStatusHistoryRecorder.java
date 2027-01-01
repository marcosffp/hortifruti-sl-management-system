package com.hortifruti.sl.hortifruti.service.purchase.combinedscore;

import com.hortifruti.sl.hortifruti.model.purchase.CombinedScoreStatusChanged;
import com.hortifruti.sl.hortifruti.model.purchase.CombinedScoreStatusHistory;
import com.hortifruti.sl.hortifruti.repository.purchase.CombinedScoreStatusHistoryRepository;
import java.time.LocalDateTime;
import java.time.ZoneId;
import lombok.RequiredArgsConstructor;
import org.springframework.context.event.EventListener;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

/**
 * Grava o histórico de status (C-05) quando o Spring Data publica {@link
 * CombinedScoreStatusChanged} ao salvar o agrupamento. Roda no mesmo thread e na mesma transação do
 * {@code save}: se a gravação falhar, a mudança de status também é desfeita (a trilha de auditoria
 * nunca fica para trás do dado).
 */
@Component
@RequiredArgsConstructor
class CombinedScoreStatusHistoryRecorder {

  static final String SYSTEM_USER = "sistema";

  private static final ZoneId BRAZIL_ZONE = ZoneId.of("America/Sao_Paulo");

  private final CombinedScoreStatusHistoryRepository repository;

  @EventListener
  void on(CombinedScoreStatusChanged event) {
    repository.save(
        CombinedScoreStatusHistory.builder()
            .combinedScoreId(event.combinedScore().getId())
            .fromStatus(event.from())
            .toStatus(event.to())
            .changedAt(LocalDateTime.now(BRAZIL_ZONE))
            .changedBy(currentUser())
            .reason(event.reason())
            .build());
  }

  /**
   * Usuário autenticado; jobs e reconciliações automáticas (sem sessão) aparecem como "sistema".
   */
  private String currentUser() {
    Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
    if (authentication == null
        || !authentication.isAuthenticated()
        || "anonymousUser".equals(authentication.getName())) {
      return SYSTEM_USER;
    }
    return authentication.getName();
  }
}
