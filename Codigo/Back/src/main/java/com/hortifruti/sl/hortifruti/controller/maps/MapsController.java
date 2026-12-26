package com.hortifruti.sl.hortifruti.controller.maps;

import com.hortifruti.sl.hortifruti.dto.freight.LocationRequest;
import com.hortifruti.sl.hortifruti.dto.maps.PlaceDetailsResponse;
import com.hortifruti.sl.hortifruti.dto.maps.PlacePredictionResponse;
import com.hortifruti.sl.hortifruti.dto.maps.RoutePointResponse;
import com.hortifruti.sl.hortifruti.service.maps.MapsService;
import jakarta.validation.Valid;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Consultas de mapas do frontend (autocomplete de endereço, detalhes e linha da rota). Exigem
 * sessão de {@code MANAGER} ou {@code EMPLOYEE} (regra {@code anyRequest} do {@code
 * SecurityConfig}); a chave do Google e o endereço do OSRM ficam só no backend.
 */
@RestController
@RequestMapping("/maps")
@RequiredArgsConstructor
public class MapsController {

  private final MapsService mapsService;

  @GetMapping("/places/autocomplete")
  public List<PlacePredictionResponse> autocomplete(
      @RequestParam("input") String input, Authentication authentication) {
    return mapsService.autocomplete(input, authentication.getName());
  }

  @GetMapping("/places/details")
  public PlaceDetailsResponse details(
      @RequestParam("placeId") String placeId, Authentication authentication) {
    return mapsService.details(placeId, authentication.getName());
  }

  @PostMapping("/route")
  public List<RoutePointResponse> route(
      @Valid @RequestBody LocationRequest request, Authentication authentication) {
    return mapsService.route(request, authentication.getName());
  }
}
