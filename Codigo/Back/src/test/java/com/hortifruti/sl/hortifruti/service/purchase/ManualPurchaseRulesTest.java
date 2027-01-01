package com.hortifruti.sl.hortifruti.service.purchase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.hortifruti.sl.hortifruti.dto.purchase.ManualPurchaseItemRequest;
import com.hortifruti.sl.hortifruti.exception.purchase.PurchaseException;
import com.hortifruti.sl.hortifruti.model.purchase.InvoiceProduct;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Regras puras da compra manual: sem Spring, sem banco, sem mocks. */
class ManualPurchaseRulesTest {

  private static ManualPurchaseItemRequest item(String q, String p) {
    return new ManualPurchaseItemRequest(
        "A", q == null ? null : new BigDecimal(q), p == null ? null : new BigDecimal(p));
  }

  @Test
  void itensSaoObrigatorios() {
    assertThatThrownBy(() -> ManualPurchaseRules.requireItems(null))
        .isInstanceOf(PurchaseException.class)
        .hasMessage("A compra precisa ter ao menos um item.");
    assertThatThrownBy(() -> ManualPurchaseRules.requireItems(List.of()))
        .hasMessage("A compra precisa ter ao menos um item.");
    assertThatCode(() -> ManualPurchaseRules.requireItems(List.of(1))).doesNotThrowAnyException();
  }

  @Test
  void quantidadeDeveSerPositiva_precoNaoPodeSerNegativo_precoZeroEhAceito() {
    assertThatThrownBy(() -> ManualPurchaseRules.validateItem(item(null, "1")))
        .hasMessage("A quantidade do item deve ser maior que zero.");
    assertThatThrownBy(() -> ManualPurchaseRules.validateItem(item("0", "1")))
        .hasMessage("A quantidade do item deve ser maior que zero.");
    assertThatThrownBy(() -> ManualPurchaseRules.validateItem(item("1", null)))
        .hasMessage("O preço do item não pode ser negativo.");
    assertThatThrownBy(() -> ManualPurchaseRules.validateItem(item("1", "-0.01")))
        .hasMessage("O preço do item não pode ser negativo.");
    assertThatCode(() -> ManualPurchaseRules.validateItem(item("0.001", "0")))
        .doesNotThrowAnyException();
  }

  @Test
  void quantidadeEChecadaAntesDoPreco() {
    assertThatThrownBy(() -> ManualPurchaseRules.validateItem(item("0", "-1")))
        .hasMessage("A quantidade do item deve ser maior que zero.");
  }

  @Test
  void totalEhASomaDePrecoVezesQuantidade() {
    List<InvoiceProduct> itens =
        List.of(
            InvoiceProduct.builder()
                .price(new BigDecimal("3.50"))
                .quantity(new BigDecimal("2"))
                .build(),
            InvoiceProduct.builder()
                .price(new BigDecimal("10"))
                .quantity(new BigDecimal("1.5"))
                .build());
    assertThat(ManualPurchaseRules.totalOf(itens)).isEqualByComparingTo("22.00");
    assertThat(ManualPurchaseRules.totalOf(List.of())).isEqualByComparingTo("0");
  }

  @Test
  void totalPrecisaSerPositivo() {
    assertThatThrownBy(() -> ManualPurchaseRules.requirePositiveTotal(BigDecimal.ZERO))
        .hasMessage("O total da compra não pode ser zero ou negativo.");
    assertThatThrownBy(() -> ManualPurchaseRules.requirePositiveTotal(new BigDecimal("-1")))
        .isInstanceOf(PurchaseException.class);
    assertThatCode(() -> ManualPurchaseRules.requirePositiveTotal(new BigDecimal("0.01")))
        .doesNotThrowAnyException();
  }
}
