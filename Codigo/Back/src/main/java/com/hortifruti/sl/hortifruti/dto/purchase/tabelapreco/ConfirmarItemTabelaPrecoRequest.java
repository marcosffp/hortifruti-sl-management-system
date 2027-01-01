package com.hortifruti.sl.hortifruti.dto.purchase.tabelapreco;

import jakarta.validation.constraints.NotBlank;

/**
 * {@code fiscalProductCode} (não {@code fiscalProductId}) pra bater com a convenção já usada no
 * resto do frontend pra referenciar um {@code FiscalProduct} (ex.: {@code
 * ManualPurchaseItemRequest.code}, {@code ProductAutocompleteField}) — o catálogo exposto ao front
 * (`GET /fiscal-products`) não inclui {@code id}.
 */
public record ConfirmarItemTabelaPrecoRequest(
    @NotBlank(message = "Informe o código do produto fiscal.") String fiscalProductCode) {}
