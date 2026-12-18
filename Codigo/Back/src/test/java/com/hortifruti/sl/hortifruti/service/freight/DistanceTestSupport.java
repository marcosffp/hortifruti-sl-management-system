package com.hortifruti.sl.hortifruti.service.freight;

import com.hortifruti.sl.hortifruti.integration.googlemaps.DistanceMatrixClient;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.client.RestTemplate;

/** Único ponto que conhece como o {@link DistanceMatrixService} é montado (muda com a extração). */
final class DistanceTestSupport {

  private DistanceTestSupport() {}

  static DistanceMatrixService newService(
      FreightService freight, RestTemplate restTemplate, String apiKey) {
    DistanceMatrixClient client = new DistanceMatrixClient(restTemplate);
    ReflectionTestUtils.setField(client, "apiKey", apiKey);
    DistanceMatrixService service = new DistanceMatrixService(freight, client);
    return service;
  }
}
