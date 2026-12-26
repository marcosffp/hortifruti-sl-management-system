package com.hortifruti.sl.hortifruti.service.maps;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.hortifruti.sl.hortifruti.exception.InvalidRequestException;
import com.hortifruti.sl.hortifruti.exception.maps.MapsProviderException;
import com.hortifruti.sl.hortifruti.exception.maps.MapsQuotaExceededException;
import com.hortifruti.sl.hortifruti.integration.maps.OsrmClient;
import com.hortifruti.sl.hortifruti.integration.maps.PlacesClient;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class MapsServiceTest {

  PlacesClient places = mock(PlacesClient.class);
  OsrmClient osrm = mock(OsrmClient.class);

  @Test
  @DisplayName(
      "A cota é consumida mesmo quando o fornecedor falha (limita consumo, não só sucesso)")
  void cotaConsumidaMesmoComFalha() {
    MapsService service = new MapsService(places, osrm, new InMemoryUsageQuota(2, 1, 1));
    when(places.autocomplete(anyString())).thenThrow(new MapsProviderException("x"));

    assertThatThrownBy(() -> service.autocomplete("Rua A", "ana"))
        .isInstanceOf(MapsProviderException.class);
    assertThatThrownBy(() -> service.autocomplete("Rua A", "ana"))
        .isInstanceOf(MapsProviderException.class);
    assertThatThrownBy(() -> service.autocomplete("Rua A", "ana"))
        .isInstanceOf(MapsQuotaExceededException.class);
    verify(places, org.mockito.Mockito.times(2)).autocomplete("Rua A");
  }

  @Test
  @DisplayName("Entrada inválida não gasta cota nem chama o fornecedor")
  void invalidaNaoGastaCota() {
    UsageQuota quota = mock(UsageQuota.class);
    MapsService service = new MapsService(places, osrm, quota);

    assertThatThrownBy(() -> service.autocomplete("  ab ", "ana"))
        .isInstanceOf(InvalidRequestException.class);
    assertThatThrownBy(() -> service.autocomplete(null, "ana"))
        .isInstanceOf(InvalidRequestException.class);
    assertThatThrownBy(() -> service.details("a b", "ana"))
        .isInstanceOf(InvalidRequestException.class);
    assertThatThrownBy(() -> service.details(null, "ana"))
        .isInstanceOf(InvalidRequestException.class);

    verifyNoInteractions(quota, places, osrm);
  }

  @Test
  @DisplayName("Entrada é aparada (strip) antes de ir ao fornecedor")
  void aparaEntrada() {
    MapsService service = new MapsService(places, osrm, new InMemoryUsageQuota(5, 5, 5));
    when(places.autocomplete("Rua A")).thenReturn(List.of());
    assertThat(service.autocomplete("   Rua A  ", "ana")).isEmpty();
    verify(places).autocomplete("Rua A");
  }
}
