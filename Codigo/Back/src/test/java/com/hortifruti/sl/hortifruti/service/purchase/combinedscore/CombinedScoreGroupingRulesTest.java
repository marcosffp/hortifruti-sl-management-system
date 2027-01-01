package com.hortifruti.sl.hortifruti.service.purchase.combinedscore;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.hortifruti.sl.hortifruti.exception.purchase.PurchaseException;
import com.hortifruti.sl.hortifruti.model.purchase.GroupedProduct;
import com.hortifruti.sl.hortifruti.model.purchase.Purchase;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Regras puras da criação de agrupamento: sem Spring, sem banco, sem mocks. */
class CombinedScoreGroupingRulesTest {

  private static final LocalDateTime D1 = LocalDateTime.of(2026, 3, 1, 0, 0);
  private static final LocalDateTime D2 = LocalDateTime.of(2026, 3, 31, 23, 59);

  @Test
  void periodoInvertidoEhRecusado_igualEOrdenadoSaoAceitos() {
    assertThatThrownBy(() -> CombinedScoreGroupingRules.requireValidPeriod(D2, D1))
        .isInstanceOf(PurchaseException.class)
        .hasMessage("Data final não pode ser anterior à data inicial.");
    assertThatCode(() -> CombinedScoreGroupingRules.requireValidPeriod(D1, D1))
        .doesNotThrowAnyException();
    assertThatCode(() -> CombinedScoreGroupingRules.requireValidPeriod(D1, D2))
        .doesNotThrowAnyException();
  }

  @Test
  void semComprasEhRecusado() {
    assertThatThrownBy(() -> CombinedScoreGroupingRules.requireAnyPurchase(List.of()))
        .hasMessage("Nenhuma compra encontrada para o cliente no período especificado.");
    assertThatCode(
            () ->
                CombinedScoreGroupingRules.requireAnyPurchase(
                    List.of(Purchase.builder().id(1L).build())))
        .doesNotThrowAnyException();
  }

  @Test
  void comprasJaAgrupadasSaoRecusadasListandoOsIds() {
    Purchase livre = Purchase.builder().id(1L).build();
    Purchase a = Purchase.builder().id(2L).combinedScoreId(50L).build();
    Purchase b = Purchase.builder().id(3L).combinedScoreId(51L).build();

    assertThatThrownBy(
            () -> CombinedScoreGroupingRules.requireNoneAlreadyGrouped(List.of(livre, a, b)))
        .hasMessage(
            "Não é possível criar o agrupamento: as compras [2, 3] já pertencem a outro agrupamento"
                + " no período especificado.");
    assertThatCode(() -> CombinedScoreGroupingRules.requireNoneAlreadyGrouped(List.of(livre)))
        .doesNotThrowAnyException();
  }

  @Test
  void totalEhASomaDosProdutosAgrupados() {
    List<GroupedProduct> produtos =
        List.of(
            GroupedProduct.builder()
                .code("1")
                .name("A")
                .totalValue(new BigDecimal("30.00"))
                .build(),
            GroupedProduct.builder()
                .code("2")
                .name("B")
                .totalValue(new BigDecimal("12.50"))
                .build());
    assertThat(CombinedScoreGroupingRules.totalOf(produtos)).isEqualByComparingTo("42.50");
    assertThat(CombinedScoreGroupingRules.totalOf(List.of())).isEqualByComparingTo("0");
  }
}
