package com.hortifruti.sl.hortifruti.dto.maps;

/** Ponto da linha da rota (só para desenhar no mapa; o frete não depende dela). */
public record RoutePointResponse(double lat, double lng) {}
