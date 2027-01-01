package com.hortifruti.sl.hortifruti.service.googleauth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;

import com.google.api.client.auth.oauth2.BearerToken;
import com.google.api.client.auth.oauth2.ClientParametersAuthentication;
import com.google.api.client.auth.oauth2.Credential;
import com.google.api.client.auth.oauth2.StoredCredential;
import com.google.api.client.auth.oauth2.TokenResponseException;
import com.google.api.client.googleapis.GoogleUtils;
import com.google.api.client.googleapis.javanet.GoogleNetHttpTransport;
import com.google.api.client.http.HttpResponseException;
import com.google.api.client.http.javanet.NetHttpTransport;
import com.google.api.client.json.gson.GsonFactory;
import com.google.api.client.util.store.DataStore;
import com.google.api.client.util.store.MemoryDataStoreFactory;
import com.google.api.services.drive.Drive;
import com.hortifruti.sl.hortifruti.support.RecordingHttpServer;
import com.hortifruti.sl.hortifruti.support.RecordingHttpServer.Requisicao;
import com.hortifruti.sl.hortifruti.support.RecordingHttpServer.Resposta;
import java.io.File;
import java.io.IOException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Caracteriza a autenticação OAuth2 do Google como o projeto a usa: renovação de token (explícita,
 * antes da chamada e após 401), {@code invalid_grant}, validação ({@link TokenValidator}),
 * reautorização ({@link TokenExceptionHandler}) e leitura da credencial persistida ({@link
 * CredentialManager}), tudo contra um servidor HTTP LOCAL — nenhuma credencial real, nenhuma
 * chamada ao Google. Rede de segurança para trocar a versão do {@code google-api-client}.
 */
class GoogleCredentialCompatibilityTest {

  private static final String SECRETS_JSON =
      "{\"web\":{\"client_id\":\"cid-teste\",\"client_secret\":\"segredo-teste\","
          + "\"auth_uri\":\"https://accounts.google.com/o/oauth2/auth\","
          + "\"token_uri\":\"https://oauth2.googleapis.com/token\","
          + "\"redirect_uris\":[\"http://localhost/cb\"]}}";

  @TempDir Path tmp;

  RecordingHttpServer servidor;
  DatabaseDataStoreFactory fabrica;
  DataStore<java.io.Serializable> armazem;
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

  private Credential credencial(String accessToken, String refreshToken, Long expiraEm) {
    Credential c =
        new Credential.Builder(BearerToken.authorizationHeaderAccessMethod())
            .setTransport(new NetHttpTransport())
            .setJsonFactory(GsonFactory.getDefaultInstance())
            .setTokenServerEncodedUrl(servidor.url() + "token")
            .setClientAuthentication(
                new ClientParametersAuthentication("cid-teste", "segredo-teste"))
            .build();
    c.setAccessToken(accessToken);
    c.setRefreshToken(refreshToken);
    c.setExpiresInSeconds(expiraEm);
    return c;
  }

  private static Resposta tokenOk(String token) {
    return Resposta.json(
        200, "{\"access_token\":\"" + token + "\",\"expires_in\":3599,\"token_type\":\"Bearer\"}");
  }

  private static String decodificar(String s) {
    return URLDecoder.decode(s, StandardCharsets.UTF_8);
  }

  // ---------------------------------------------------------------- renovação de token

  @Test
  @DisplayName(
      "refreshToken troca o refresh token por novo access token (form grant_type=refresh_token)")
  void refreshExplicito() throws IOException {
    servidor.enfileirar(tokenOk("novo-token"));
    Credential c = credencial("velho", "rt-1", 10L);

    assertThat(c.refreshToken()).isTrue();

    assertThat(c.getAccessToken()).isEqualTo("novo-token");
    assertThat(c.getExpiresInSeconds()).isGreaterThan(3000);
    Requisicao r = servidor.requisicoes().get(0);
    assertThat(r.metodo()).isEqualTo("POST");
    assertThat(r.caminho()).isEqualTo("/token");
    assertThat(r.header("Content-Type")).startsWith("application/x-www-form-urlencoded");
    assertThat(decodificar(r.corpo()))
        .contains("grant_type=refresh_token")
        .contains("refresh_token=rt-1")
        .contains("client_id=cid-teste")
        .contains("client_secret=segredo-teste");
  }

  @Test
  @DisplayName("Token prestes a expirar é renovado ANTES da chamada à API, que usa o token novo")
  void renovacaoAntesDaChamada() throws IOException {
    servidor.enfileirar(tokenOk("novo-token"), Resposta.json(200, "{\"files\":[]}"));
    Drive drive = drive(credencial("velho", "rt-1", 10L));

    drive.files().list().execute();

    assertThat(servidor.requisicoes()).hasSize(2);
    assertThat(servidor.requisicoes().get(0).caminho()).isEqualTo("/token");
    Requisicao chamada = servidor.requisicoes().get(1);
    assertThat(chamada.caminho()).isEqualTo("/drive/v3/files");
    assertThat(chamada.header("Authorization")).isEqualTo("Bearer novo-token");
  }

  @Test
  @DisplayName("Resposta 401 da API renova o token e repete a chamada uma vez com o token novo")
  void renovacaoAposRespostaNaoAutorizada() throws IOException {
    servidor.enfileirar(
        Resposta.json(401, "{\"error\":{\"code\":401,\"message\":\"Invalid Credentials\"}}"),
        tokenOk("novo-token"),
        Resposta.json(200, "{\"files\":[]}"));
    Drive drive = drive(credencial("expirado-no-google", "rt-1", 3600L));

    assertThat(drive.files().list().execute().getFiles()).isEmpty();

    assertThat(servidor.requisicoes()).hasSize(3);
    assertThat(servidor.requisicoes().get(0).header("Authorization"))
        .isEqualTo("Bearer expirado-no-google");
    assertThat(servidor.requisicoes().get(1).caminho()).isEqualTo("/token");
    assertThat(servidor.requisicoes().get(2).header("Authorization"))
        .isEqualTo("Bearer novo-token");
  }

  @Test
  @DisplayName("invalid_grant no refresh: TokenResponseException com details.error = invalid_grant")
  void refreshInvalidGrant() {
    servidor.enfileirar(
        Resposta.json(
            400,
            "{\"error\":\"invalid_grant\",\"error_description\":\"Token has been expired or revoked.\"}"));
    Credential c = credencial("velho", "rt-revogado", 10L);

    assertThatThrownBy(c::refreshToken)
        .isInstanceOfSatisfying(
            TokenResponseException.class,
            e -> {
              assertThat(e.getStatusCode()).isEqualTo(400);
              assertThat(e.getDetails().getError()).isEqualTo("invalid_grant");
            });
  }

  @Test
  @DisplayName("Servidor de token com erro 500: refreshToken devolve false e mantém o token antigo")
  void refreshErroDeServidor() throws IOException {
    servidor.enfileirar(Resposta.json(500, "{\"error\":\"server_error\"}"));
    Credential c = credencial("velho", "rt-1", 10L);

    assertThat(c.refreshToken()).isFalse();
    assertThat(c.getAccessToken()).isEqualTo("velho");
  }

  @Test
  @DisplayName(
      "Erro 4xx sem corpo de erro OAuth no servidor de token também chega como exceção HTTP")
  void refreshErroDeCliente() {
    servidor.enfileirar(Resposta.status(403));
    Credential c = credencial("velho", "rt-1", 10L);

    assertThatThrownBy(c::refreshToken).isInstanceOf(HttpResponseException.class);
  }

  // ---------------------------------------------------------------- TokenValidator

  @Test
  @DisplayName(
      "TokenValidator: token válido por mais de 60 s dispensa rede; nulo e sem refresh são inválidos")
  void validadorSemRede() {
    TokenValidator v = new TokenValidator();

    assertThat(v.isValidCredential(credencial("ok", "rt", 3600L))).isTrue();
    assertThat(v.isValidCredential(null)).isFalse();
    assertThat(v.isValidCredential(credencial("expirando", null, 10L))).isFalse();
    assertThat(servidor.requisicoes()).isEmpty();
  }

  @Test
  @DisplayName(
      "TokenValidator: renova com o refresh token quando o access token está perto de expirar")
  void validadorRenova() {
    servidor.enfileirar(tokenOk("novo-token"));
    Credential c = credencial("velho", "rt-1", 10L);

    assertThat(new TokenValidator().isValidCredential(c)).isTrue();
    assertThat(c.getAccessToken()).isEqualTo("novo-token");
  }

  @Test
  @DisplayName(
      "TokenValidator: falha de renovação (invalid_grant) é engolida e a credencial é inválida")
  void validadorEngoleFalhaDeRenovacao() {
    servidor.enfileirar(Resposta.json(400, "{\"error\":\"invalid_grant\"}"));

    assertThat(new TokenValidator().isValidCredential(credencial("velho", "rt-x", 10L))).isFalse();
  }

  // ---------------------------------------------------------------- TokenExceptionHandler

  @Test
  @DisplayName(
      "invalid_grant: limpa a credencial persistida e devolve o sentinela com a URL de autorização")
  void handlerInvalidGrant() throws Exception {
    armazem.set("user", new StoredCredential().setAccessToken("a").setRefreshToken("r"));
    servidor.enfileirar(Resposta.json(400, "{\"error\":\"invalid_grant\"}"));
    TokenResponseException e =
        (TokenResponseException)
            catchThrowable(() -> credencial("velho", "rt-x", 10L).refreshToken());

    Credential resultado =
        new TokenExceptionHandler(fabrica)
            .handleTokenException(e, new NetHttpTransport(), config());

    assertThat(armazem.isEmpty()).as("credencial persistida apagada").isTrue();
    String token = resultado.getAccessToken();
    assertThat(token)
        .startsWith("AUTHORIZATION_REQUIRED:https://accounts.google.com/o/oauth2/auth?");
    String url = decodificar(token);
    assertThat(url)
        .contains("client_id=cid-teste")
        .contains("access_type=offline")
        .contains("response_type=code")
        .contains("redirect_uri=http://localhost/cb")
        .contains("state=backup")
        .contains("https://www.googleapis.com/auth/drive")
        .contains("https://www.googleapis.com/auth/gmail.send");
  }

  private static Throwable catchThrowable(org.assertj.core.api.ThrowableAssert.ThrowingCallable c) {
    return org.assertj.core.api.Assertions.catchThrowable(c);
  }

  // ---------------------------------------------------------------- CredentialManager

  @Test
  @DisplayName("CredentialManager sem credencial salva: devolve o sentinela de autorização")
  void gerenteSemCredencial() throws IOException {
    CredentialManager gerente =
        new CredentialManager(new TokenValidator(), new TokenExceptionHandler(fabrica), fabrica);

    Credential c = gerente.getCredentials(new NetHttpTransport(), config());

    assertThat(c.getAccessToken())
        .startsWith("AUTHORIZATION_REQUIRED:https://accounts.google.com/");
  }

  @Test
  @DisplayName("CredentialManager com credencial salva e válida: devolve a credencial persistida")
  void gerenteComCredencialSalva() throws IOException {
    armazem.set(
        "user",
        new StoredCredential()
            .setAccessToken("token-salvo")
            .setRefreshToken("rt-salvo")
            .setExpirationTimeMilliseconds(System.currentTimeMillis() + 3_600_000L));
    CredentialManager gerente =
        new CredentialManager(new TokenValidator(), new TokenExceptionHandler(fabrica), fabrica);

    Credential c = gerente.getCredentials(new NetHttpTransport(), config());

    assertThat(c.getAccessToken()).isEqualTo("token-salvo");
    assertThat(c.getRefreshToken()).isEqualTo("rt-salvo");
  }

  // ---------------------------------------------------------------- transporte e truststore

  @Test
  @DisplayName(
      "GoogleNetHttpTransport.newTrustedTransport() é criado e o truststore tem certificados")
  void transporteConfiavel() throws Exception {
    NetHttpTransport transporte = GoogleNetHttpTransport.newTrustedTransport();

    assertThat(transporte).isNotNull();
    assertThat(transporte.isMtls()).isFalse();
    assertThat(GoogleUtils.getCertificateTrustStore().size()).isGreaterThan(0);
  }

  // ---------------------------------------------------------------- utilitários

  private CredentialConfig config() {
    return CredentialConfig.builder()
        .applicationName("teste")
        .redirectUri("http://localhost/cb")
        .credentialsFile(arquivoSecrets)
        .authOrigin("backup")
        .build();
  }

  private Drive drive(Credential credencial) {
    return new Drive.Builder(new NetHttpTransport(), GsonFactory.getDefaultInstance(), credencial)
        .setRootUrl(servidor.url())
        .build();
  }
}
