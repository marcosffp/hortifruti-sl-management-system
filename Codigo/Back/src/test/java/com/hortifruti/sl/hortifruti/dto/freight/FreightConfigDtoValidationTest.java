package com.hortifruti.sl.hortifruti.dto.freight;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.validation.Validation;
import jakarta.validation.Validator;
import java.math.BigDecimal;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Só as restrições com evidência: divisores do cálculo ({@code > 0}) e o teto do {@code
 * decimal(12,4)}. Sinal negativo, percentuais acima de 100 e faixas de preço NÃO são restringidos
 * (sem regra comercial confirmada); os testes abaixo registram isso de propósito.
 */
class FreightConfigDtoValidationTest {

  private final Validator validator = Validation.buildDefaultValidatorFactory().getValidator();

  private static FreightConfigDTO dto(
      BigDecimal kmPerLiter, BigDecimal fuel, BigDecimal hours, BigDecimal margin) {
    return new FreightConfigDTO(
        kmPerLiter, fuel, null, null, null, null, null, null, hours, null, margin, null);
  }

  private Set<String> mensagens(FreightConfigDTO dto) {
    return validator.validate(dto).stream().map(v -> v.getMessage()).collect(Collectors.toSet());
  }

  @Test
  @DisplayName("PATCH parcial (todos nulos) é válido")
  void todosNulos() {
    assertThat(validator.validate(dto(null, null, null, null))).isEmpty();
  }

  @Test
  @DisplayName("Os valores iniciais de produção são válidos")
  void valoresIniciais() {
    FreightConfigDTO inicial =
        new FreightConfigDTO(
            new BigDecimal("10.0"),
            new BigDecimal("6.30"),
            new BigDecimal("0.15"),
            new BigDecimal("0.04"),
            new BigDecimal("0.53"),
            new BigDecimal("0.14"),
            new BigDecimal("1600.00"),
            new BigDecimal("39.37"),
            new BigDecimal("192.0"),
            new BigDecimal("15.0"),
            new BigDecimal("20.0"),
            new BigDecimal("3.00"));
    assertThat(validator.validate(inicial)).isEmpty();
  }

  @Test
  @DisplayName("Divisores do cálculo não aceitam zero nem negativo")
  void divisoresPositivos() {
    assertThat(mensagens(dto(BigDecimal.ZERO, null, null, null)))
        .containsExactly("O consumo (km/l) deve ser maior que zero.");
    assertThat(mensagens(dto(new BigDecimal("-1"), null, null, null)))
        .containsExactly("O consumo (km/l) deve ser maior que zero.");
    assertThat(mensagens(dto(null, null, BigDecimal.ZERO, null)))
        .containsExactly("As horas mensais trabalhadas devem ser maiores que zero.");
    assertThat(validator.validate(dto(new BigDecimal("0.0001"), null, new BigDecimal("1"), null)))
        .isEmpty();
  }

  @Test
  @DisplayName("Acima do que cabe em decimal(12,4) é recusado; o limite exato é aceito")
  void tetoDaColuna() {
    assertThat(validator.validate(dto(null, new BigDecimal("99999999.9999"), null, null)))
        .isEmpty();
    assertThat(mensagens(dto(null, new BigDecimal("100000000"), null, null)))
        .containsExactly("Valor acima do máximo permitido (99999999,9999).");
  }

  @Test
  @DisplayName("Sem regra confirmada: zero e negativos em custos/percentuais NÃO são recusados")
  void naoInventaRegraComercial() {
    assertThat(validator.validate(dto(null, new BigDecimal("-1"), null, new BigDecimal("-5"))))
        .isEmpty();
    assertThat(validator.validate(dto(null, BigDecimal.ZERO, null, new BigDecimal("250"))))
        .isEmpty();
  }
}
