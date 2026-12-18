package com.hortifruti.sl.hortifruti.dto.maps;

import com.fasterxml.jackson.annotation.JsonProperty;

/** Sugestão de endereço. O nome {@code place_id} é o contrato já usado pelo frontend. */
public record PlacePredictionResponse(
    String description, @JsonProperty("place_id") String placeId) {}
