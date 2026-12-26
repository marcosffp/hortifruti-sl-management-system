package com.hortifruti.sl.hortifruti.service.purchase;

import com.hortifruti.sl.hortifruti.dto.purchase.ManualPurchaseItemRequest;
import com.hortifruti.sl.hortifruti.exception.purchase.PurchaseException;
import com.hortifruti.sl.hortifruti.model.purchase.InvoiceProduct;
import java.math.BigDecimal;
import java.util.List;

/**
 * Regras de negócio da compra manual, sem dependência de Spring, repositório ou HTTP: validação de
 * item, total e exigência de total positivo. Antes estavam duplicadas em {@link
 * PurchaseService#createManualPurchase} e {@link PurchaseService#addInvoiceProduct}. A ORDEM das
 * checagens e as mensagens são parte do contrato com o front e não podem mudar.
 */
final class ManualPurchaseRules {

  private ManualPurchaseRules() {}

  static void requireItems(List<?> items) {
    if (items == null || items.isEmpty()) {
      throw new PurchaseException("A compra precisa ter ao menos um item.");
    }
  }

  /** Quantidade > 0 e preço >= 0 (preço zero é aceito aqui; o total é validado à parte). */
  static void validateItem(ManualPurchaseItemRequest item) {
    if (item.quantity() == null || item.quantity().compareTo(BigDecimal.ZERO) <= 0) {
      throw new PurchaseException("A quantidade do item deve ser maior que zero.");
    }
    if (item.price() == null || item.price().compareTo(BigDecimal.ZERO) < 0) {
      throw new PurchaseException("O preço do item não pode ser negativo.");
    }
  }

  /** Soma de preço × quantidade dos itens. */
  static BigDecimal totalOf(List<InvoiceProduct> products) {
    return products.stream()
        .map(product -> product.getPrice().multiply(product.getQuantity()))
        .reduce(BigDecimal.ZERO, BigDecimal::add);
  }

  static void requirePositiveTotal(BigDecimal total) {
    if (total.compareTo(BigDecimal.ZERO) <= 0) {
      throw new PurchaseException("O total da compra não pode ser zero ou negativo.");
    }
  }
}
