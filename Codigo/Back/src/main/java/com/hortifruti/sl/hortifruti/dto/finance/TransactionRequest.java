package com.hortifruti.sl.hortifruti.dto.finance;

import com.hortifruti.sl.hortifruti.model.finance.Category;
import com.hortifruti.sl.hortifruti.model.finance.TransactionType;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Corpo de {@code PUT /transactions/{id}}.
 *
 * <p>{@code document}, {@code codHistory}, {@code sourceAgency} e {@code batch} são OPCIONAIS: na
 * entidade são {@code nullable} e as importações os gravam vazios ({@code Sicoob} sempre grava
 * {@code ""} em {@code codHistory}/{@code sourceAgency}/{@code batch}; {@code numeroDocumento} pode
 * vir vazio). Exigi-los ({@code @NotBlank}) tornava impossível editar qualquer lançamento do Sicoob
 * e levou o frontend a preencher {@code "001"} no lugar do valor real. Aqui {@code null} significa
 * "não alterar" (ver {@code TransactionMapper#updateTransactionFromRequest}); {@code document} em
 * branco limpa o documento ({@code TransactionProcessingService}).
 */
public record TransactionRequest(
    @NotNull LocalDate transactionDate,
    @Size(max = 255) String codHistory,
    @NotBlank String history,
    @NotNull BigDecimal amount,
    @NotNull Category category,
    @NotNull TransactionType transactionType,
    @Size(max = 255) String document,
    @Size(max = 255) String sourceAgency,
    @Size(max = 255) String batch) {}
