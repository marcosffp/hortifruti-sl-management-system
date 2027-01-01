package com.hortifruti.sl.hortifruti.controller.freight;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.hortifruti.sl.hortifruti.dto.freight.DistanceFreightResponse;
import com.hortifruti.sl.hortifruti.dto.freight.FreightConfigDTO;
import com.hortifruti.sl.hortifruti.exception.GlobalExceptionHandler;
import com.hortifruti.sl.hortifruti.service.freight.DistanceMatrixService;
import com.hortifruti.sl.hortifruti.service.freight.FreightPropertiesService;
import java.math.BigDecimal;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/**
 * Contrato HTTP de {@code /distance}. O front ({@code freightService.ts}) envia {@code {origin:
 * {lat,lng}, destination: {lat,lng}}} e só checa {@code response.ok}; um corpo sem origem/destino
 * antes gerava NPE no service (500) e agora é 400 com a mensagem do DTO.
 */
class DistanceControllerContractTest {

  DistanceMatrixService distance = mock(DistanceMatrixService.class);
  FreightPropertiesService config = mock(FreightPropertiesService.class);
  MockMvc mvc =
      MockMvcBuilders.standaloneSetup(new DistanceController(distance, config))
          .setControllerAdvice(new GlobalExceptionHandler())
          .build();

  @Test
  @DisplayName("Corpo válido continua 200 com distance/duration/freight")
  void corpoValido() throws Exception {
    when(distance.calculateDistanceAndFreight(any()))
        .thenReturn(new DistanceFreightResponse("12,3 km", "20 min", new BigDecimal("45.50")));

    mvc.perform(
            post("/distance")
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    "{\"origin\":{\"lat\":-19.9,\"lng\":-43.9},"
                        + "\"destination\":{\"lat\":-19.8,\"lng\":-43.8}}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.distance").value("12,3 km"))
        .andExpect(jsonPath("$.duration").value("20 min"))
        .andExpect(jsonPath("$.freight").value(45.50));
  }

  @Test
  @DisplayName("Sem origem -> 400 (antes: NPE no service = 500) e o service nem é chamado")
  void semOrigem() throws Exception {
    mvc.perform(
            post("/distance")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"destination\":{\"lat\":-19.8,\"lng\":-43.8}}"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error").value("Erro de validação"))
        .andExpect(jsonPath("$.message").value("A origem é obrigatória."));
    verify(distance, never()).calculateDistanceAndFreight(any());
  }

  @Test
  @DisplayName("Sem destino -> 400")
  void semDestino() throws Exception {
    mvc.perform(
            post("/distance")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"origin\":{\"lat\":-19.8,\"lng\":-43.8}}"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.message").value("O destino é obrigatório."));
  }

  @Test
  @DisplayName("Coordenadas fora do intervalo geográfico -> 400")
  void coordenadaInvalida() throws Exception {
    mvc.perform(
            post("/distance")
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    "{\"origin\":{\"lat\":91,\"lng\":-43.9},"
                        + "\"destination\":{\"lat\":-19.8,\"lng\":-43.8}}"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.message").value("Latitude inválida."));
  }

  @Test
  @DisplayName("PATCH parcial de freight-config chega ao service só com os campos enviados")
  void patchParcial() throws Exception {
    when(config.updateFreightConfig(any())).thenAnswer(i -> i.getArgument(0));

    mvc.perform(
            patch("/distance/freight-config")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"fuelPrice\":6.5}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.fuelPrice").value(6.5))
        .andExpect(jsonPath("$.fixedFee").doesNotExist());
    verify(config).updateFreightConfig(any(FreightConfigDTO.class));
  }

  @Test
  @DisplayName("PATCH com km/l = 0 -> 400 (divisor do cálculo) e o service não é chamado")
  void patchComDivisorZero() throws Exception {
    mvc.perform(
            patch("/distance/freight-config")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"kmPerLiterConsumption\":0}"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.message").value("O consumo (km/l) deve ser maior que zero."));
    verify(config, never()).updateFreightConfig(any());
  }
}
