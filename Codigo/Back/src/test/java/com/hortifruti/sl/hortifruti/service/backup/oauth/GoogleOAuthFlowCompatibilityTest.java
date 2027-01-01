package com.hortifruti.sl.hortifruti.service.backup.oauth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.google.api.client.auth.oauth2.StoredCredential;
import com.google.api.client.auth.oauth2.TokenResponseException;
import com.google.api.client.googleapis.auth.oauth2.GoogleAuthorizationCodeFlow;
import com.google.api.client.http.javanet.NetHttpTransport;
import com.google.api.client.json.gson.GsonFactory;
import com.google.api.client.util.store.DataStore;
import com.google.api.client.util.store.MemoryDataStoreFactory;
import com.hortifruti.sl.hortifruti.config.Base64FileDecoder;
import com.hortifruti.sl.hortifruti.exception.BackupException;
import com.hortifruti.sl.hortifruti.service.googleauth.DatabaseDataStoreFactory;
import com.hortifruti.sl.hortifruti.support.RecordingHttpServer;
import com.hortifruti.sl.hortifruti.support.RecordingHttpServer.Requisicao;
import com.hortifruti.sl.hortifruti.support.RecordingHttpServer.Resposta;
import java.io.File;
import java.io.IOException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * Caracteriza o fluxo de AUTORIZAÇÃO OAuth2 do Google: criação do fluxo ({@link
 * AuthorizationFlowFactory}: escopos, acesso offline, URL de autorização) e troca do código pelo
 * token ({@link TokenProcessor}), esta última contra um servidor HTTP LOCAL no lugar do endpoint de
 * token do Google. Sem credenciais reais e sem rede externa.
 */
class GoogleOAuthFlowCompatibilityTest {

  private static final String SECRETS_JSON =
      "{\"web\":{\"client_id\":\"cid-teste\",\"client_secret\":\"segredo-teste\","
          + "\"auth_uri\":\"https://accounts.google.com/o/oauth2/auth\","
          + "\"token_uri\":\"https://oauth2.googleapis.com/token\","
          + "\"redirect_uris\":[\"http://localhost/cb\"]}}";

  @TempDir Path tmp;

  RecordingHttpServer servidor;
  DataStore<java.io.Serializable> armazem;
  DatabaseDataStoreFactory fabrica;
  File arquivoSecrets;

  @BeforeEach
  @SuppressWarnings({"unchecked", "rawtypes"})
  void setUp() throws IOException {
    servidor = RecordingHttpServer.iniciar();
    armazem = new MemoryDataStoreFactory().getDataStore("StoredCredential");
    fabrica = mock(DatabaseDataStoreFactory.class);
    doReturn(armazem).when(fabrica).getDataStore(anyString());
    arquivoSecrets = Files.writeString(tmp.resolve("credentials.json"), SECRETS_JSON).toFile();
  }

  @AfterEach
  void tearDown() {
    servidor.close();
  }

  private static String decodificar(String s) {
    return URLDecoder.decode(s, StandardCharsets.UTF_8);
  }

  // ---------------------------------------------------------------- AuthorizationFlowFactory

  @Test
  @DisplayName(
      "Fluxo criado com escopos Drive + Gmail.send, acesso offline e URL de autorização completa")
  void fluxoDeAutorizacao() throws IOException {
    Base64FileDecoder decoder = mock(Base64FileDecoder.class);
    when(decoder.getGoogleDriveCredentialsFile()).thenReturn(arquivoSecrets);
    AuthorizationFlowFactory fabricaDeFluxo = new AuthorizationFlowFactory(decoder, fabrica);

    OAuthFlowContext contexto = fabricaDeFluxo.createFlowContext();

    assertThat(contexto.getHttpTransport()).isNotNull();
    GoogleAuthorizationCodeFlow fluxo = contexto.getFlow();
    assertThat(fluxo.getScopes())
        .containsExactlyInAnyOrder(
            "https://www.googleapis.com/auth/drive", "https://www.googleapis.com/auth/gmail.send");
    assertThat(fluxo.getAccessType()).isEqualTo("offline");
    assertThat(fluxo.getClientId()).isEqualTo("cid-teste");
    assertThat(fluxo.getCredentialDataStore()).isSameAs(armazem);

    String url =
        decodificar(
            fluxo
                .newAuthorizationUrl()
                .setRedirectUri("http://localhost/cb")
                .setState("backup")
                .build());
    assertThat(url)
        .startsWith("https://accounts.google.com/o/oauth2/auth?")
        .contains("client_id=cid-teste")
        .contains("response_type=code")
        .contains("access_type=offline")
        .contains("redirect_uri=http://localhost/cb")
        .contains("state=backup");
  }

  @Test
  @DisplayName(
      "Arquivo de credenciais inexistente: BackupException 'Erro ao criar contexto do fluxo OAuth.'")
  void fluxoSemArquivoDeCredenciais() {
    Base64FileDecoder decoder = mock(Base64FileDecoder.class);
    when(decoder.getGoogleDriveCredentialsFile())
        .thenReturn(tmp.resolve("nao-existe.json").toFile());

    assertThatThrownBy(() -> new AuthorizationFlowFactory(decoder, fabrica).createFlowContext())
        .isInstanceOf(BackupException.class)
        .hasMessage("Erro ao criar contexto do fluxo OAuth.");
  }

  // ---------------------------------------------------------------- TokenProcessor

  private OAuthFlowContext contextoApontandoParaServidorLocal() throws IOException {
    NetHttpTransport transporte = new NetHttpTransport();
    GoogleAuthorizationCodeFlow fluxo =
        new GoogleAuthorizationCodeFlow.Builder(
                transporte,
                GsonFactory.getDefaultInstance(),
                "cid-teste",
                "segredo-teste",
                List.of("https://www.googleapis.com/auth/drive"))
            .setDataStoreFactory(fabrica)
            .setAccessType("offline")
            .setTokenServerUrl(new com.google.api.client.http.GenericUrl(servidor.url() + "token"))
            .build();
    return OAuthFlowContext.builder().httpTransport(transporte).flow(fluxo).build();
  }

  private TokenProcessor processador() {
    TokenProcessor p = new TokenProcessor();
    ReflectionTestUtils.setField(p, "redirectUri", "http://localhost/cb");
    return p;
  }

  @Test
  @DisplayName("Código de autorização é trocado por token e a credencial é persistida como 'user'")
  void trocaDoCodigoPeloToken() throws IOException {
    servidor.enfileirar(
        Resposta.json(
            200,
            "{\"access_token\":\"at-1\",\"refresh_token\":\"rt-1\",\"expires_in\":3599,"
                + "\"token_type\":\"Bearer\"}"));

    processador().processAuthorizationCode("codigo-abc", contextoApontandoParaServidorLocal());

    Requisicao r = servidor.requisicoes().get(0);
    assertThat(r.metodo()).isEqualTo("POST");
    assertThat(r.caminho()).isEqualTo("/token");
    assertThat(decodificar(r.corpo()))
        .contains("grant_type=authorization_code")
        .contains("code=codigo-abc")
        .contains("redirect_uri=http://localhost/cb")
        .contains("client_id=cid-teste")
        .contains("client_secret=segredo-teste");
    StoredCredential salva = (StoredCredential) armazem.get("user");
    assertThat(salva).isNotNull();
    assertThat(salva.getAccessToken()).isEqualTo("at-1");
    assertThat(salva.getRefreshToken()).isEqualTo("rt-1");
  }

  @Test
  @DisplayName("Código inválido (invalid_grant): TokenResponseException e nada é persistido")
  void trocaDoCodigoInvalido() {
    servidor.enfileirar(Resposta.json(400, "{\"error\":\"invalid_grant\"}"));

    assertThatThrownBy(
            () ->
                processador()
                    .processAuthorizationCode("codigo-ruim", contextoApontandoParaServidorLocal()))
        .isInstanceOfSatisfying(
            TokenResponseException.class,
            e -> assertThat(e.getDetails().getError()).isEqualTo("invalid_grant"));
    assertThat(armazemVazio()).isTrue();
  }

  private boolean armazemVazio() {
    try {
      return armazem.isEmpty();
    } catch (IOException e) {
      throw new IllegalStateException(e);
    }
  }
}
