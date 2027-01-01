package com.hortifruti.sl.hortifruti.dto.purchase;

import com.hortifruti.sl.hortifruti.model.purchase.Status;
import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * {@code combinedScoreId} é {@code null} para compra avulsa — o front usa isso para decidir se o
 * cliente pode ser trocado direto na compra ou só pelo agrupamento. {@code combinedScoreStatus} é o
 * status desse agrupamento (ou {@code null} se avulsa): uma compra presa a um agrupamento {@code
 * CANCELADO*} continua vinculada e não pode entrar em outro, e a tela precisa explicar isso.
 */
public record PurchaseResponse(
    Long id,
    LocalDateTime purchaseDate,
    BigDecimal total,
    LocalDateTime updatedAt,
    Long combinedScoreId,
    Status combinedScoreStatus) {}
