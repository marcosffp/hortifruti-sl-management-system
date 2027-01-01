package com.hortifruti.sl.hortifruti.dto.maps;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

/** Detalhes de um endereço. Os nomes dos campos seguem o contrato já usado pelo frontend. */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record PlaceDetailsResponse(
    String address,
    @JsonProperty("place_id") String placeId,
    String rua,
    String bairro,
    String cidade,
    String estado,
    Coordinates coordenadas,
    String googleMapsUrl) {

  public record Coordinates(double lat, double lng) {}
}
