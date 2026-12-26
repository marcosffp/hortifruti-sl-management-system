package com.hortifruti.sl.hortifruti.controller.maps;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;

import com.hortifruti.sl.hortifruti.config.RequestIdFilter;
import com.hortifruti.sl.hortifruti.config.auth.DeviceTokenAuthFilter;
import com.hortifruti.sl.hortifruti.config.auth.DeviceTokenValidator;
import com.hortifruti.sl.hortifruti.config.auth.RateLimitingFilter;
import com.hortifruti.sl.hortifruti.config.auth.SecurityConfig;
import com.hortifruti.sl.hortifruti.config.auth.SecurityFilter;
import com.hortifruti.sl.hortifruti.config.auth.TokenBlocklist;
import com.hortifruti.sl.hortifruti.config.auth.TokenConfiguration;
import com.hortifruti.sl.hortifruti.dto.maps.PlaceDetailsResponse;
import com.hortifruti.sl.hortifruti.dto.maps.PlacePredictionResponse;
import com.hortifruti.sl.hortifruti.dto.maps.RoutePointResponse;
import com.hortifruti.sl.hortifruti.exception.GlobalExceptionHandler;
import com.hortifruti.sl.hortifruti.exception.maps.MapsProviderException;
import com.hortifruti.sl.hortifruti.integration.maps.OsrmClient;
import com.hortifruti.sl.hortifruti.integration.maps.PlacesClient;
import com.hortifruti.sl.hortifruti.model.Role;
import com.hortifruti.sl.hortifruti.model.User;
import com.hortifruti.sl.hortifruti.repository.UserRepository;
import com.hortifruti.sl.hortifruti.service.maps.InMemoryUsageQuota;
import com.hortifruti.sl.hortifruti.service.maps.MapsService;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.springframework.test.context.web.WebAppConfiguration;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

/**
 * P-01 — endpoints de mapas com a cadeia de segurança REAL (SecurityConfig, SecurityFilter,
 * RateLimitingFilter, GlobalExceptionHandler) e o MapsService/cota REAIS; só os fornecedores
 * (Google Places e OSRM) são simulados. Nenhuma chamada externa, nenhuma chave, nenhuma coordenada
 * real (coordenadas fictícias do equador).
 *
 * <p>O teste central prova a correção do problema reproduzido em {@code
 * RateLimitingSharedIpReproductionTest}: duas pessoas atrás do MESMO IP usam o autocomplete sem se
 * prejudicar, e quem passa da própria cota é limitado sem afetar a outra.
 */
@ExtendWith(SpringExtension.class)
@WebAppConfiguration
@ContextConfiguration(classes = MapsEndpointsSecurityTest.Config.class)
@TestPropertySource(
    properties = {
      "frontend.url=http://localhost:3000",
      "backend.url=http://localhost:8080",
      "jwt.secret=segredo-de-teste-da-cadeia-real-0123456789abcdef",
      "jwt.expiration-minutes=60",
      "r2.environment=test"
    })
class MapsEndpointsSecurityTest {

  static final UserRepository USERS = mock(UserRepository.class);
  static final DeviceTokenValidator DEVICES = mock(DeviceTokenValidator.class);
  static final PlacesClient PLACES = mock(PlacesClient.class);
  static final OsrmClient OSRM = mock(OsrmClient.class);

  @Configuration
  @EnableWebMvc
  @Import({
    SecurityConfig.class,
    SecurityFilter.class,
    RateLimitingFilter.class,
    DeviceTokenAuthFilter.class,
    TokenConfiguration.class,
    TokenBlocklist.class,
    RequestIdFilter.class,
    GlobalExceptionHandler.class
  })
  static class Config {
    @Bean
    UserRepository userRepository() {
      return USERS;
    }

    @Bean
    DeviceTokenValidator deviceTokenValidator() {
      return DEVICES;
    }

    @Bean
    MapsController mapsController() {
      return new MapsController(new MapsService(PLACES, OSRM, new InMemoryUsageQuota(60, 30, 20)));
    }
  }

  @Autowired WebApplicationContext context;
  @Autowired TokenConfiguration tokens;
  @Autowired RequestIdFilter requestIdFilter;

  MockMvc mvc;

  @BeforeEach
  void setUp() {
    reset(USERS, DEVICES, PLACES, OSRM);
    mvc =
        MockMvcBuilders.webAppContextSetup(context)
            .addFilters(requestIdFilter)
            .apply(springSecurity())
            .build();
  }

  private String tokenDe(long id, String username, Role role) {
    User u = User.builder().id(id).username(username).role(role).build();
    when(USERS.findByUsername(username)).thenReturn(u);
    when(USERS.findById(id)).thenReturn(Optional.of(u));
    return tokens.generateToken(User.builder().id(id).username(username).role(role).build());
  }

  /** Todas as requisições partem do MESMO IP (o servidor/NAT compartilhado do caso reproduzido). */
  private MockHttpServletRequestBuilder req(
      HttpMethod method, String path, String token, String ip) {
    MockHttpServletRequestBuilder b =
        MockMvcRequestBuilders.request(method, path)
            .with(
                r -> {
                  r.setRemoteAddr(ip);
                  return r;
                });
    return token == null ? b : b.header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
  }

  private MockHttpServletResponse call(MockHttpServletRequestBuilder b) throws Exception {
    return mvc.perform(b).andReturn().getResponse();
  }

  private MockHttpServletRequestBuilder autocomplete(String token, String ip, String input) {
    return req(HttpMethod.GET, "/maps/places/autocomplete", token, ip).param("input", input);
  }

  @Test
  @DisplayName("Anônimo: 401 nas três rotas e nenhum fornecedor é chamado")
  void anonimoNaoAlcancaFornecedor() throws Exception {
    assertThat(call(autocomplete(null, "10.1.0.1", "Rua das Flores")).getStatus()).isEqualTo(401);
    assertThat(
            call(req(HttpMethod.GET, "/maps/places/details", null, "10.1.0.1")
                    .param("placeId", "ChIJabc"))
                .getStatus())
        .isEqualTo(401);
    assertThat(
            call(req(HttpMethod.POST, "/maps/route", null, "10.1.0.1")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(coords(0, 0, 0.1, 0.1)))
                .getStatus())
        .isEqualTo(401);
    verifyNoInteractions(PLACES, OSRM);
  }

  @Test
  @DisplayName("Token inválido: 401 (sinal para o front tentar o refresh) e nenhum fornecedor")
  void tokenInvalido() throws Exception {
    assertThat(call(autocomplete("lixo.lixo.lixo", "10.1.0.2", "Rua das Flores")).getStatus())
        .isEqualTo(401);
    verifyNoInteractions(PLACES);
  }

  @Test
  @DisplayName("EMPLOYEE e MANAGER usam o autocomplete; o contrato mantém o campo place_id")
  void perfisPermitidos() throws Exception {
    when(PLACES.autocomplete("Rua das Flores"))
        .thenReturn(
            List.of(new PlacePredictionResponse("Rua das Flores, Cidade Fictícia", "ChIJ_abc-1")));
    for (Role role : new Role[] {Role.EMPLOYEE, Role.MANAGER}) {
      String t = tokenDe(role.ordinal() + 1, role.name() + "@x.invalid", role);
      MockHttpServletResponse r = call(autocomplete(t, "10.1.0.3", "Rua das Flores"));
      assertThat(r.getStatus()).as(role.name()).isEqualTo(200);
      assertThat(r.getContentAsString(StandardCharsets.UTF_8))
          .contains("\"place_id\":\"ChIJ_abc-1\"")
          .contains("\"description\":\"Rua das Flores, Cidade Fictícia\"");
    }
  }

  @Test
  @DisplayName(
      "CORREÇÃO DO P-01: duas pessoas atrás do MESMO IP fazem 40 consultas cada sem nenhum 429")
  void doisUsuariosNoMesmoIpNaoSePrejudicam() throws Exception {
    when(PLACES.autocomplete(anyString())).thenReturn(List.of());
    String a = tokenDe(11, "a@x.invalid", Role.EMPLOYEE);
    String b = tokenDe(12, "b@x.invalid", Role.MANAGER);
    String ipCompartilhado = "10.2.0.9";

    int bloqueadas = 0;
    for (int i = 0; i < 40; i++) {
      if (call(autocomplete(a, ipCompartilhado, "Avenida " + i + "x")).getStatus() == 429)
        bloqueadas++;
      if (call(autocomplete(b, ipCompartilhado, "Travessa " + i + "x")).getStatus() == 429)
        bloqueadas++;
    }
    // Antes (via /auth/me do servidor Next) o 11º pedido do IP já retornava 429.
    assertThat(bloqueadas).isZero();
  }

  @Test
  @DisplayName(
      "Quem passa da PRÓPRIA cota (60/min) recebe 429; outra pessoa no mesmo IP segue normal")
  void excessoDeUmUsuarioNaoAfetaOutro() throws Exception {
    when(PLACES.autocomplete(anyString())).thenReturn(List.of());
    String abusivo = tokenDe(21, "abusivo@x.invalid", Role.EMPLOYEE);
    String normal = tokenDe(22, "normal@x.invalid", Role.EMPLOYEE);
    String ip = "10.3.0.7";

    int ok = 0;
    int limitadas = 0;
    for (int i = 0; i < 80; i++) {
      int s = call(autocomplete(abusivo, ip, "Rua numero " + i)).getStatus();
      if (s == 200) ok++;
      if (s == 429) limitadas++;
    }
    assertThat(ok).isEqualTo(60);
    assertThat(limitadas).isEqualTo(20);

    MockHttpServletResponse outra = call(autocomplete(normal, ip, "Rua da outra pessoa"));
    assertThat(outra.getStatus()).isEqualTo(200);

    MockHttpServletResponse bloqueada = call(autocomplete(abusivo, ip, "mais uma"));
    assertThat(bloqueada.getStatus()).isEqualTo(429);
    assertThat(bloqueada.getContentAsString(StandardCharsets.UTF_8))
        .contains("Muitas Requisições")
        .contains("Aguarde alguns segundos");
  }

  @Test
  @DisplayName(
      "Entrada inválida: 400 e o fornecedor NÃO é chamado (nem a cota é gasta para o lixo)")
  void entradaInvalida() throws Exception {
    String t = tokenDe(31, "v@x.invalid", Role.EMPLOYEE);
    assertThat(call(autocomplete(t, "10.4.0.1", "ab")).getStatus()).isEqualTo(400);
    assertThat(call(autocomplete(t, "10.4.0.1", "x".repeat(201))).getStatus()).isEqualTo(400);
    for (String ruim :
        new String[] {"x&fields=reviews", "abc?key=outra", "a b", "../etc", "a".repeat(301)}) {
      assertThat(
              call(req(HttpMethod.GET, "/maps/places/details", t, "10.4.0.1")
                      .param("placeId", ruim))
                  .getStatus())
          .as(ruim)
          .isEqualTo(400);
    }
    verifyNoInteractions(PLACES);
  }

  @Test
  @DisplayName("Rota: coordenadas fora da faixa -> 400 sem chamar o OSRM; válidas -> pontos")
  void rota() throws Exception {
    String t = tokenDe(41, "r@x.invalid", Role.MANAGER);
    for (String body :
        new String[] {coords(91, 0, 0, 0), coords(0, 181, 0, 0), coords(0, 0, -91, 0)}) {
      assertThat(
              call(req(HttpMethod.POST, "/maps/route", t, "10.5.0.1")
                      .contentType(MediaType.APPLICATION_JSON)
                      .content(body))
                  .getStatus())
          .isEqualTo(400);
    }
    verifyNoInteractions(OSRM);

    when(OSRM.route(anyDouble(), anyDouble(), anyDouble(), anyDouble()))
        .thenReturn(List.of(new RoutePointResponse(0, 0), new RoutePointResponse(0.1, 0.1)));
    MockHttpServletResponse ok =
        call(
            req(HttpMethod.POST, "/maps/route", t, "10.5.0.1")
                .contentType(MediaType.APPLICATION_JSON)
                .content(coords(0, 0, 0.1, 0.1)));
    assertThat(ok.getStatus()).isEqualTo(200);
    assertThat(ok.getContentAsString())
        .isEqualTo("[{\"lat\":0.0,\"lng\":0.0},{\"lat\":0.1,\"lng\":0.1}]");
  }

  @Test
  @DisplayName(
      "Fornecedor fora do ar: 502 com mensagem genérica, sem chave nem detalhe do fornecedor")
  void fornecedorForaDoAr() throws Exception {
    when(PLACES.autocomplete(anyString()))
        .thenThrow(new MapsProviderException("Não foi possível consultar endereços agora."));
    String t = tokenDe(51, "f@x.invalid", Role.EMPLOYEE);
    MockHttpServletResponse r = call(autocomplete(t, "10.6.0.1", "Rua das Flores"));
    assertThat(r.getStatus()).isEqualTo(502);
    String corpo = r.getContentAsString(StandardCharsets.UTF_8);
    assertThat(corpo)
        .contains("Serviço de mapas indisponível")
        .doesNotContain("key=")
        .doesNotContain("Exception");
  }

  @Test
  @DisplayName("Detalhes: contrato com place_id e coordenadas aninhadas")
  void detalhes() throws Exception {
    when(PLACES.details("ChIJ_abc-1"))
        .thenReturn(
            new PlaceDetailsResponse(
                "Rua A, 10",
                "ChIJ_abc-1",
                "Rua A",
                null,
                "Cidade",
                "MG",
                new PlaceDetailsResponse.Coordinates(0.0, 0.0),
                "https://www.google.com/maps/search/?api=1&query=x"));
    String t = tokenDe(61, "d@x.invalid", Role.EMPLOYEE);
    MockHttpServletResponse r =
        call(
            req(HttpMethod.GET, "/maps/places/details", t, "10.7.0.1")
                .param("placeId", "ChIJ_abc-1"));
    assertThat(r.getStatus()).isEqualTo(200);
    assertThat(r.getContentAsString())
        .contains("\"place_id\":\"ChIJ_abc-1\"")
        .contains("\"coordenadas\":{\"lat\":0.0,\"lng\":0.0}")
        .doesNotContain("bairro"); // nulo não é enviado (mesmo contrato anterior)
  }

  private static String coords(double oLat, double oLng, double dLat, double dLng) {
    return String.format(
        java.util.Locale.ROOT,
        "{\"origin\":{\"lat\":%s,\"lng\":%s},\"destination\":{\"lat\":%s,\"lng\":%s}}",
        oLat,
        oLng,
        dLat,
        dLng);
  }
}
