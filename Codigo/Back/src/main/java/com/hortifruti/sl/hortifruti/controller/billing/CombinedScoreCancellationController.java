package com.hortifruti.sl.hortifruti.controller.billing;

import com.hortifruti.sl.hortifruti.dto.common.MessageResponse;
import com.hortifruti.sl.hortifruti.service.billing.CombinedScoreCancellationService;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.AllArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Endpoint de cancelamento de agrupamento. Mantém a rota {@code DELETE /combined-scores/{id}}
 * (mesma raiz do {@code CombinedScoreController}): só mudou de classe porque o cancelamento
 * orquestra NF-e e boleto ({@code service.billing}), e o controller de {@code purchase} não deve
 * depender dessa orquestração.
 */
@RestController
@AllArgsConstructor
@RequestMapping("/combined-scores")
@Tag(
    name = "CombinedScore Management",
    description = "Operações relacionadas ao gerenciamento de scores combinados")
public class CombinedScoreCancellationController {

  private final CombinedScoreCancellationService combinedScoreCancellationService;

  @DeleteMapping("/{id}")
  public ResponseEntity<MessageResponse> cancelGrouping(@PathVariable Long id) {
    combinedScoreCancellationService.cancelGrouping(id);
    return ResponseEntity.ok(new MessageResponse("Agrupamento cancelado com sucesso."));
  }
}
