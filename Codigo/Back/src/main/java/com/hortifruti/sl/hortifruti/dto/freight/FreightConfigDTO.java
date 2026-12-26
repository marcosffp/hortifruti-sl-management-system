package com.hortifruti.sl.hortifruti.dto.freight;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import java.math.BigDecimal;

/**
 * Configuração do frete. Só há duas famílias de restrição, ambas com evidência no código/esquema —
 * nenhuma regra comercial foi inventada (sinal, teto de percentual e faixa de preço seguem em
 * aberto; ver relatório da Etapa 3.8):
 *
 * <ul>
 *   <li>{@code kmPerLiterConsumption} e {@code monthlyHoursWorked} são DIVISORES em {@code
 *       FreightService}; zero faz {@code BigDecimal.divide} lançar {@code ArithmeticException} e
 *       derruba todo cálculo de frete, então precisam ser {@code > 0}.
 *   <li>Todos os campos são {@code decimal(12,4)} no banco: o maior valor representável é {@code
 *       99999999.9999}. Acima disso a gravação falha.
 * </ul>
 *
 * Campos {@code null} não são validados porque o PATCH é parcial (o mapper ignora nulos).
 */
public record FreightConfigDTO(
    @DecimalMin(
            value = "0",
            inclusive = false,
            message = "O consumo (km/l) deve ser maior que zero.")
        @DecimalMax(value = MAX, message = MSG_MAX)
        BigDecimal kmPerLiterConsumption,
    @DecimalMax(value = MAX, message = MSG_MAX) BigDecimal fuelPrice,
    @DecimalMax(value = MAX, message = MSG_MAX) BigDecimal maintenanceCostPerKm,
    @DecimalMax(value = MAX, message = MSG_MAX) BigDecimal tireCostPerKm,
    @DecimalMax(value = MAX, message = MSG_MAX) BigDecimal depreciationCostPerKm,
    @DecimalMax(value = MAX, message = MSG_MAX) BigDecimal insuranceCostPerKm,
    @DecimalMax(value = MAX, message = MSG_MAX) BigDecimal baseSalary,
    @DecimalMax(value = MAX, message = MSG_MAX) BigDecimal chargesPercentage,
    @DecimalMin(
            value = "0",
            inclusive = false,
            message = "As horas mensais trabalhadas devem ser maiores que zero.")
        @DecimalMax(value = MAX, message = MSG_MAX)
        BigDecimal monthlyHoursWorked,
    @DecimalMax(value = MAX, message = MSG_MAX) BigDecimal administrativeCostsPercentage,
    @DecimalMax(value = MAX, message = MSG_MAX) BigDecimal marginPercentage,
    @DecimalMax(value = MAX, message = MSG_MAX) BigDecimal fixedFee) {

  /** Maior valor de {@code decimal(12,4)}. */
  static final String MAX = "99999999.9999";

  static final String MSG_MAX = "Valor acima do máximo permitido (99999999,9999).";
}
