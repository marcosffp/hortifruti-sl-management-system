package com.hortifruti.sl.hortifruti.service.freight;

import com.hortifruti.sl.hortifruti.dto.freight.DistanceFreightResponse;
import com.hortifruti.sl.hortifruti.dto.freight.DistanceResponse;
import com.hortifruti.sl.hortifruti.dto.freight.FreightCalculationRequest;
import com.hortifruti.sl.hortifruti.dto.freight.LocationRequest;
import com.hortifruti.sl.hortifruti.integration.googlemaps.DistanceMatrixClient;
import java.math.BigDecimal;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class DistanceMatrixService {

  private final FreightService freightService;

  private final DistanceMatrixClient distanceMatrixClient;

  public DistanceFreightResponse calculateDistanceAndFreight(LocationRequest locationRequest) {
    DistanceResponse distanceResponse = fetchDistanceAndDuration(locationRequest);

    FreightCalculationRequest freightRequest = createFreightRequest(distanceResponse);
    BigDecimal freight = freightService.calculateFreight(freightRequest);

    return buildDistanceFreightResponse(distanceResponse, freight);
  }

  private DistanceResponse fetchDistanceAndDuration(LocationRequest locationRequest) {
    double originLat = locationRequest.origin().lat();
    double originLng = locationRequest.origin().lng();
    double destLat = locationRequest.destination().lat();
    double destLng = locationRequest.destination().lng();

    return getDistance(originLat, originLng, destLat, destLng);
  }

  private FreightCalculationRequest createFreightRequest(DistanceResponse distanceResponse) {
    String distanceKm = extractNumericValue(distanceResponse.distance());
    String durationMinutes = extractNumericValue(distanceResponse.duration());

    return new FreightCalculationRequest(distanceKm, durationMinutes);
  }

  private DistanceFreightResponse buildDistanceFreightResponse(
      DistanceResponse distanceResponse, BigDecimal freight) {
    return new DistanceFreightResponse(
        distanceResponse.distance(), distanceResponse.duration(), freight);
  }

  private String extractNumericValue(String value) {
    return value.replaceAll("[^\\d.,]", "").replace(",", ".");
  }

  public DistanceResponse getDistance(
      double originLat, double originLng, double destLat, double destLng) {
    return distanceMatrixClient.getDistance(originLat, originLng, destLat, destLng);
  }
}
