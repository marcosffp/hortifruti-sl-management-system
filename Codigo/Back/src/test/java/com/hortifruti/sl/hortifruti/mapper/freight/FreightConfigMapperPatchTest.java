package com.hortifruti.sl.hortifruti.mapper.freight;

import static org.assertj.core.api.Assertions.assertThat;

import com.hortifruti.sl.hortifruti.dto.freight.FreightConfigDTO;
import com.hortifruti.sl.hortifruti.model.freight.FreightConfig;
import java.math.BigDecimal;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mapstruct.factory.Mappers;

/**
 * O front ({@code FreightConfigsModal}) envia no PATCH apenas os campos alterados. A atualização
 * precisa preservar os demais: antes, o MapStruct copiava {@code null} sobre a entidade ({@code NOT
 * NULL}), então qualquer edição parcial falhava ou apagava a configuração.
 */
class FreightConfigMapperPatchTest {

  private final FreightConfigMapper mapper = Mappers.getMapper(FreightConfigMapper.class);

  private static FreightConfig existente() {
    return FreightConfig.builder()
        .id(1L)
        .kmPerLiterConsumption(new BigDecimal("8.0"))
        .fuelPrice(new BigDecimal("6.0"))
        .maintenanceCostPerKm(new BigDecimal("0.3"))
        .tireCostPerKm(new BigDecimal("0.2"))
        .depreciationCostPerKm(new BigDecimal("0.1"))
        .insuranceCostPerKm(new BigDecimal("0.05"))
        .baseSalary(new BigDecimal("2000"))
        .chargesPercentage(new BigDecimal("30"))
        .monthlyHoursWorked(new BigDecimal("220"))
        .administrativeCostsPercentage(new BigDecimal("10"))
        .marginPercentage(new BigDecimal("20"))
        .fixedFee(new BigDecimal("15"))
        .build();
  }

  @Test
  @DisplayName("Campo enviado é atualizado; campos ausentes (null) são preservados")
  void patchParcialPreservaOsDemais() {
    FreightConfig entidade = existente();
    FreightConfigDTO soCombustivel =
        new FreightConfigDTO(
            null,
            new BigDecimal("6.5"),
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null);

    mapper.updateEntityFromDTO(entidade, soCombustivel);

    assertThat(entidade.getFuelPrice()).isEqualByComparingTo("6.5");
    assertThat(entidade.getKmPerLiterConsumption()).isEqualByComparingTo("8.0");
    assertThat(entidade.getFixedFee()).isEqualByComparingTo("15");
    assertThat(entidade.getMarginPercentage()).isEqualByComparingTo("20");
    assertThat(entidade.getId()).isEqualTo(1L);
  }

  @Test
  @DisplayName("Zero enviado explicitamente é um valor, não ausência")
  void zeroEhValor() {
    FreightConfig entidade = existente();
    FreightConfigDTO zerarTaxa =
        new FreightConfigDTO(
            null, null, null, null, null, null, null, null, null, null, null, BigDecimal.ZERO);

    mapper.updateEntityFromDTO(entidade, zerarTaxa);

    assertThat(entidade.getFixedFee()).isEqualByComparingTo("0");
    assertThat(entidade.getFuelPrice()).isEqualByComparingTo("6.0");
  }
}
