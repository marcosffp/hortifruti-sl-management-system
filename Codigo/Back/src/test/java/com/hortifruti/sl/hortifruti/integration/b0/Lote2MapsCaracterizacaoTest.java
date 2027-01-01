package com.hortifruti.sl.hortifruti.integration.b0;

import static com.hortifruti.sl.hortifruti.support.LoopbackHttp.desfecho;
import static org.assertj.core.api.Assertions.assertThat;

import com.hortifruti.sl.hortifruti.config.maps.MapsRestClientConfig;
import com.hortifruti.sl.hortifruti.integration.maps.OsrmClient;
import com.hortifruti.sl.hortifruti.integration.maps.PlacesClient;
import com.hortifruti.sl.hortifruti.support.Caracterizacao;
import com.hortifruti.sl.hortifruti.support.LoopbackHttp;
import com.hortifruti.sl.hortifruti.support.LoopbackHttp.Falha;
import com.hortifruti.sl.hortifruti.support.RecordingHttpServer.Requisicao;
import com.hortifruti.sl.hortifruti.support.RecordingHttpServer.Resposta;
import java.util.concurrent.Callable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.web.client.RestClient;

/**
 * B0, lote 2 — OSRM e Google Places contra sockets reais. Redirects (3xx) NÃO entram aqui: são da
 * B2 (proteção anti-SSRF). Os prazos reais do bean ({@code mapsRestClient}, 3 s/8 s) não são
 * exercitados (lentos); o cenário de timeout usa 150 ms. Fotografia em {@code
 * b0/caracterizacao.tsv}.
 */
class Lote2MapsCaracterizacaoTest {

  private static final String SEGREDO = "TEST_SECRET_123";

  /** Bean REAL de produção; os testes só trocam fábrica (prazos curtos) e destino. */
  private static final RestClient MAPAS = new MapsRestClientConfig().mapsRestClient();

  private static OsrmClient osrm(RestClient rest) {
    return new OsrmClient(rest, "http://osrm.test", "hortifruti-teste");
  }

  private static PlacesClient places(RestClient rest) {
    return new PlacesClient(rest, "", SEGREDO);
  }

  private static void rodar(String chave, LoopbackHttp lb, Callable<?> c) throws Exception {
    String d = desfecho(c);
    int noServidor = lb.aguardarServidor(lb.tentativas());
    Caracterizacao.conferir(chave, d + " | cliente=" + lb.tentativas() + " servidor=" + noServidor);
    assertThat(d).doesNotContain(SEGREDO);
  }

  // ---------------------------------------------------------------- OSRM
  @ParameterizedTest(name = "OSRM: {0}")
  @EnumSource(Falha.class)
  @DisplayName("OsrmClient: desfecho por falha")
  void osrmPorFalha(Falha f) throws Exception {
    try (LoopbackHttp lb = new LoopbackHttp().comBase(MAPAS)) {
      OsrmClient c = osrm(lb.restClient(f));
      rodar("osrm." + f, lb, () -> c.route(-19.9, -43.9, -19.8, -43.8));
    }
  }

  @ParameterizedTest(name = "OSRM 200 com code={0}")
  @ValueSource(strings = {"NoRoute", "InvalidQuery", "NoSegment", "TooBig"})
  @DisplayName("OsrmClient: código de erro do OSRM no corpo")
  void osrmCodigoNoCorpo(String code) throws Exception {
    try (LoopbackHttp lb = new LoopbackHttp().comBase(MAPAS)) {
      OsrmClient c = osrm(lb.restClient(Resposta.json(200, "{\"code\":\"" + code + "\"}")));
      rodar("osrm.CODE_" + code, lb, () -> c.route(-19.9, -43.9, -19.8, -43.8));
    }
  }

  @Test
  @DisplayName("OsrmClient: requisição (GET, lng,lat, User-Agent) e rota válida")
  void osrmRequisicaoERotaValida() throws Exception {
    try (LoopbackHttp lb = new LoopbackHttp().comBase(MAPAS)) {
      OsrmClient c =
          osrm(
              lb.restClient(
                  Resposta.json(
                      200,
                      "{\"code\":\"Ok\",\"routes\":[{\"geometry\":{\"coordinates\":"
                          + "[[-43.9,-19.9],[-43.85,-19.85],[-43.8,-19.8]]}}]}")));

      var pontos = c.route(-19.9, -43.9, -19.8, -43.8);

      assertThat(pontos).hasSize(3);
      assertThat(pontos.get(0).lat()).isEqualTo(-19.9);
      assertThat(pontos.get(0).lng()).isEqualTo(-43.9);
      Requisicao req = lb.servidor().requisicoes().get(0);
      assertThat(req.metodo()).isEqualTo("GET");
      assertThat(req.uri())
          .isEqualTo(
              "/route/v1/driving/-43.900000,-19.900000;-43.800000,-19.800000"
                  + "?overview=full&geometries=geojson");
      assertThat(req.header("User-Agent")).isEqualTo("hortifruti-teste");
      assertThat(req.header("Accept"))
          .isEqualTo("text/plain, application/json, application/yaml, application/*+json, */*");
    }
  }

  // ---------------------------------------------------------------- Places
  @ParameterizedTest(name = "Places autocomplete: {0}")
  @EnumSource(Falha.class)
  @DisplayName("PlacesClient.autocomplete: desfecho por falha")
  void placesAutocompletePorFalha(Falha f) throws Exception {
    try (LoopbackHttp lb = new LoopbackHttp().comBase(MAPAS)) {
      PlacesClient c = places(lb.restClient(f));
      rodar("placesAuto." + f, lb, () -> c.autocomplete("rua das flores"));
    }
  }

  @ParameterizedTest(name = "Places details: {0}")
  @EnumSource(Falha.class)
  @DisplayName("PlacesClient.details: desfecho por falha")
  void placesDetailsPorFalha(Falha f) throws Exception {
    try (LoopbackHttp lb = new LoopbackHttp().comBase(MAPAS)) {
      PlacesClient c = places(lb.restClient(f));
      rodar("placesDet." + f, lb, () -> c.details("PLACE_ID_1"));
    }
  }

  @ParameterizedTest(name = "Places 200 com status={0}")
  @ValueSource(
      strings = {
        "ZERO_RESULTS",
        "OVER_QUERY_LIMIT",
        "REQUEST_DENIED",
        "INVALID_REQUEST",
        "UNKNOWN_ERROR"
      })
  @DisplayName("PlacesClient: status de erro do Google no corpo de um HTTP 200")
  void placesStatusNoCorpo(String status) throws Exception {
    try (LoopbackHttp lb = new LoopbackHttp().comBase(MAPAS)) {
      String corpo =
          "{\"status\":\"" + status + "\",\"error_message\":\"detalhe\",\"predictions\":[]}";
      PlacesClient c = places(lb.restClient(Resposta.json(200, corpo)));
      rodar("placesAuto.STATUS_" + status, lb, () -> c.autocomplete("rua"));
    }
    try (LoopbackHttp lb = new LoopbackHttp().comBase(MAPAS)) {
      String corpo = "{\"status\":\"" + status + "\",\"error_message\":\"detalhe\"}";
      PlacesClient c = places(lb.restClient(Resposta.json(200, corpo)));
      rodar("placesDet.STATUS_" + status, lb, () -> c.details("PLACE_ID_1"));
    }
  }

  @Test
  @DisplayName("PlacesClient: requisição (GET, parâmetros, chave uma vez) e tipos da resposta")
  void placesRequisicaoETipos() throws Exception {
    try (LoopbackHttp lb = new LoopbackHttp().comBase(MAPAS)) {
      PlacesClient c =
          places(
              lb.restClient(
                  Resposta.json(
                      200,
                      "{\"status\":\"OK\",\"predictions\":[{\"description\":\"Rua das Flores, BH\","
                          + "\"place_id\":\"abc\",\"types\":[\"route\"]}]}")));

      var r = c.autocomplete("rua das flores & ç");

      assertThat(r).hasSize(1);
      assertThat(r.get(0).description()).isEqualTo("Rua das Flores, BH");
      assertThat(r.get(0).placeId()).isEqualTo("abc");
      Requisicao req = lb.servidor().requisicoes().get(0);
      assertThat(req.metodo()).isEqualTo("GET");
      assertThat(req.caminho()).isEqualTo("/maps/api/place/autocomplete/json");
      assertThat(req.uri())
          .contains("input=rua%20das%20flores%20%26%20%C3%A7")
          .contains("language=pt-BR")
          .contains("key=" + SEGREDO);
      assertThat(req.uri().split("key=", -1)).hasSize(2); // chave enviada uma única vez
      assertThat(req.header("Accept"))
          .isEqualTo("text/plain, application/json, application/yaml, application/*+json, */*");
    }
  }
}
