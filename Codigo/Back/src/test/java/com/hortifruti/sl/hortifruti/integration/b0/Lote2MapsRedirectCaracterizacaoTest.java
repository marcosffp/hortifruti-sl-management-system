package com.hortifruti.sl.hortifruti.integration.b0;

import static com.hortifruti.sl.hortifruti.support.LoopbackHttp.desfecho;
import static org.assertj.core.api.Assertions.assertThat;

import com.hortifruti.sl.hortifruti.config.maps.MapsRestClientConfig;
import com.hortifruti.sl.hortifruti.integration.maps.OsrmClient;
import com.hortifruti.sl.hortifruti.integration.maps.PlacesClient;
import com.hortifruti.sl.hortifruti.support.Caracterizacao;
import com.hortifruti.sl.hortifruti.support.LoopbackHttp;
import com.hortifruti.sl.hortifruti.support.RecordingHttpServer;
import com.hortifruti.sl.hortifruti.support.RecordingHttpServer.Resposta;
import java.util.Map;
import java.util.concurrent.Callable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.web.client.RestClient;

/**
 * B2 — proteção anti-SSRF dos clientes de mapas (OSRM e Places): um redirecionamento (301, 302,
 * 307, 308) NUNCA pode ser seguido, nem para outro host, nem para um endereço interno (inclusive o
 * de metadados de nuvem 169.254.169.254), nem para o mesmo host. Usa o bean REAL de produção
 * (fábrica sem redirect, prazos 3 s/8 s); só o destino físico é desviado para o servidor local,
 * mantendo a URL real do provedor. Servidor "externo" separado prova que nada chegou a ele.
 * Fotografia em {@code b0/caracterizacao.tsv}.
 */
class Lote2MapsRedirectCaracterizacaoTest {

  private static final String SEGREDO = "TEST_SECRET_123";

  /** Único ponto que conhece o tipo do cliente HTTP dos mapas (muda com a migração). */
  private static RestClient mapas(int porta) {
    // bean REAL (fábrica sem redirect, 3 s/8 s); só o destino físico é desviado
    return new MapsRestClientConfig()
        .mapsRestClient()
        .mutate()
        .requestInterceptor(LoopbackHttp.paraLocal(porta, null))
        .build();
  }

  private static String destino(
      String alvo, RecordingHttpServer externo, RecordingHttpServer origem) {
    return switch (alvo) {
      case "OUTRO_HOST" -> "http://localhost:" + externo.porta() + "/destino-externo";
      case "METADATA" -> "http://169.254.169.254/latest/meta-data/";
      default -> "http://localhost:" + origem.porta() + "/destino-no-mesmo-host";
    };
  }

  @ParameterizedTest(name = "{0} {1} {2}")
  @CsvSource({
    "osrm,301,OUTRO_HOST", "osrm,302,OUTRO_HOST", "osrm,307,OUTRO_HOST", "osrm,308,OUTRO_HOST",
    "osrm,301,METADATA", "osrm,302,METADATA", "osrm,307,METADATA", "osrm,308,METADATA",
    "osrm,301,MESMO_HOST", "osrm,302,MESMO_HOST", "osrm,307,MESMO_HOST", "osrm,308,MESMO_HOST",
    "placesAuto,301,OUTRO_HOST", "placesAuto,302,OUTRO_HOST", "placesAuto,307,OUTRO_HOST",
        "placesAuto,308,OUTRO_HOST",
    "placesAuto,301,METADATA", "placesAuto,302,METADATA", "placesAuto,307,METADATA",
        "placesAuto,308,METADATA",
    "placesAuto,301,MESMO_HOST", "placesAuto,302,MESMO_HOST", "placesAuto,307,MESMO_HOST",
        "placesAuto,308,MESMO_HOST",
    "placesDet,301,OUTRO_HOST", "placesDet,302,OUTRO_HOST", "placesDet,307,OUTRO_HOST",
        "placesDet,308,OUTRO_HOST",
    "placesDet,301,METADATA", "placesDet,302,METADATA", "placesDet,307,METADATA",
        "placesDet,308,METADATA",
    "placesDet,301,MESMO_HOST", "placesDet,302,MESMO_HOST", "placesDet,307,MESMO_HOST",
        "placesDet,308,MESMO_HOST"
  })
  @DisplayName("Redirecionamento 3xx não é seguido (nenhuma requisição ao destino)")
  void redirecionamentoNaoESeguido(String cliente, int status, String alvo) throws Exception {
    try (RecordingHttpServer origem = RecordingHttpServer.iniciar();
        RecordingHttpServer externo = RecordingHttpServer.iniciar()) {
      String location = destino(alvo, externo, origem);
      origem.padrao(r -> new Resposta(status, Map.of("Location", location), ""));
      externo.padrao(
          r -> Resposta.json(200, "{\"status\":\"OK\",\"routes\":[],\"predictions\":[]}"));
      RestClient rest = mapas(origem.porta());
      Callable<?> chamada =
          switch (cliente) {
            case "osrm" -> {
              OsrmClient c = new OsrmClient(rest, "http://osrm.test", "hortifruti-teste");
              yield () -> c.route(-19.9, -43.9, -19.8, -43.8);
            }
            case "placesAuto" -> {
              PlacesClient c = new PlacesClient(rest, "", SEGREDO);
              yield () -> c.autocomplete("rua das flores");
            }
            default -> {
              PlacesClient c = new PlacesClient(rest, "", SEGREDO);
              yield () -> c.details("PLACE_ID_1");
            }
          };

      String d = desfecho(chamada);

      assertThat(externo.requisicoes()).as("nada chegou ao outro host").isEmpty();
      assertThat(origem.requisicoes()).as("a origem foi consultada uma única vez").hasSize(1);
      assertThat(origem.requisicoes().get(0).caminho()).doesNotContain("destino");
      assertThat(d).doesNotContain(SEGREDO);
      Caracterizacao.conferir(
          "mapsRedirect." + cliente + "." + status + "." + alvo,
          d
              + " | origem="
              + origem.requisicoes().size()
              + " externo="
              + externo.requisicoes().size());
    }
  }
}
