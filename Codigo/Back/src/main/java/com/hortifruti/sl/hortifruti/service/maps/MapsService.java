package com.hortifruti.sl.hortifruti.service.maps;

import com.hortifruti.sl.hortifruti.dto.freight.LocationRequest;
import com.hortifruti.sl.hortifruti.dto.maps.PlaceDetailsResponse;
import com.hortifruti.sl.hortifruti.dto.maps.PlacePredictionResponse;
import com.hortifruti.sl.hortifruti.dto.maps.RoutePointResponse;
import com.hortifruti.sl.hortifruti.exception.InvalidRequestException;
import com.hortifruti.sl.hortifruti.integration.maps.OsrmClient;
import com.hortifruti.sl.hortifruti.integration.maps.PlacesClient;
import java.util.List;
import java.util.regex.Pattern;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * Operações de mapas para o frontend: valida a entrada, aplica a cota por pessoa e só então chama o
 * fornecedor. A cota é consumida ANTES da chamada externa, inclusive quando o fornecedor falha: o
 * objetivo é limitar o consumo, não só o sucesso.
 */
@Service
@RequiredArgsConstructor
public class MapsService {

  static final int MIN_INPUT = 3;
  static final int MAX_INPUT = 200;

  /** {@code place_id} do Google: só letras, dígitos, {@code _} e {@code -}. */
  static final Pattern PLACE_ID = Pattern.compile("^[A-Za-z0-9_-]{1,300}$");

  private final PlacesClient placesClient;
  private final OsrmClient osrmClient;
  private final UsageQuota quota;

  public List<PlacePredictionResponse> autocomplete(String input, String username) {
    String text = input == null ? "" : input.strip();
    if (text.length() < MIN_INPUT || text.length() > MAX_INPUT) {
      throw new InvalidRequestException(
          "Informe entre " + MIN_INPUT + " e " + MAX_INPUT + " caracteres para buscar o endereço.");
    }
    quota.consume(MapsOperation.AUTOCOMPLETE, username);
    return placesClient.autocomplete(text);
  }

  public PlaceDetailsResponse details(String placeId, String username) {
    if (placeId == null || !PLACE_ID.matcher(placeId).matches()) {
      throw new InvalidRequestException("Identificador de endereço inválido.");
    }
    quota.consume(MapsOperation.DETAILS, username);
    return placesClient.details(placeId);
  }

  public List<RoutePointResponse> route(LocationRequest request, String username) {
    quota.consume(MapsOperation.ROUTE, username);
    return osrmClient.route(
        request.origin().lat(),
        request.origin().lng(),
        request.destination().lat(),
        request.destination().lng());
  }
}
