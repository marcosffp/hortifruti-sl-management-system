package com.hortifruti.sl.hortifruti.service.purchase.combinedscore;

import com.hortifruti.sl.hortifruti.exception.purchase.PurchaseException;
import com.hortifruti.sl.hortifruti.model.purchase.GroupedProduct;
import com.hortifruti.sl.hortifruti.model.purchase.Purchase;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * Regras de negócio da criação de um agrupamento (CombinedScore), sem dependência de Spring,
 * repositório ou HTTP: período válido, compras elegíveis e total. {@link
 * CombinedScoreService#createCombinedScore} segue sendo quem coordena (consulta, persistência e
 * transação); a ORDEM em que ele chama estas regras e as mensagens são parte do comportamento
 * validado e não podem mudar.
 */
final class CombinedScoreGroupingRules {

  private CombinedScoreGroupingRules() {}

  static void requireValidPeriod(LocalDateTime start, LocalDateTime end) {
    if (end.isBefore(start)) {
      throw new PurchaseException("Data final não pode ser anterior à data inicial.");
    }
  }

  static void requireAnyPurchase(List<Purchase> purchases) {
    if (purchases.isEmpty()) {
      throw new PurchaseException(
          "Nenhuma compra encontrada para o cliente no período especificado.");
    }
  }

  /**
   * {@code combinedScoreId} só fica não-nulo enquanto a compra pertence a um agrupamento ainda
   * ativo — um agrupamento cancelado/excluído limpa esse campo. Sem esta checagem, a mesma compra
   * podia entrar em dois agrupamentos (períodos sobrepostos, duplo clique), contando a mesma
   * receita duas vezes.
   */
  static void requireNoneAlreadyGrouped(List<Purchase> purchases) {
    List<Long> alreadyGrouped =
        purchases.stream()
            .filter(purchase -> purchase.getCombinedScoreId() != null)
            .map(Purchase::getId)
            .toList();
    if (!alreadyGrouped.isEmpty()) {
      throw new PurchaseException(
          "Não é possível criar o agrupamento: as compras "
              + alreadyGrouped
              + " já pertencem a outro agrupamento no período especificado.");
    }
  }

  /** Total do agrupamento = soma dos totais dos produtos agrupados. */
  static BigDecimal totalOf(List<GroupedProduct> groupedProducts) {
    return groupedProducts.stream()
        .map(GroupedProduct::getTotalValue)
        .reduce(BigDecimal.ZERO, BigDecimal::add);
  }
}
