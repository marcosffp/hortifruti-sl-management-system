package com.hortifruti.sl.hortifruti.dto.finance;

import com.hortifruti.sl.hortifruti.model.finance.Bank;
import com.hortifruti.sl.hortifruti.model.finance.Category;
import com.hortifruti.sl.hortifruti.model.finance.StatementOrigin;
import com.hortifruti.sl.hortifruti.model.finance.TransactionType;
import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Resposta de lançamento. {@code codHistory}, {@code sourceAgency} e {@code batch} são os metadados
 * bancários da importação (podem ser {@code null} ou vazios); precisam estar aqui para o cliente
 * devolvê-los intactos em {@code PUT /transactions/{id}} em vez de inventar valores.
 */
public record TransactionResponse(
    Long id,
    String document,
    String history,
    Category category,
    TransactionType transactionType,
    LocalDate transactionDate,
    BigDecimal amount,
    Bank bank,
    StatementOrigin origin,
    String codHistory,
    String sourceAgency,
    String batch) {}
