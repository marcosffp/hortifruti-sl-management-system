package com.hortifruti.sl.hortifruti.service.backup.folders;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.google.api.client.auth.oauth2.BearerToken;
import com.google.api.client.auth.oauth2.Credential;
import com.google.api.client.http.HttpResponseException;
import com.google.api.client.http.javanet.NetHttpTransport;
import com.google.api.client.json.gson.GsonFactory;
import com.google.api.services.drive.Drive;
import com.hortifruti.sl.hortifruti.exception.BackupException;
import com.hortifruti.sl.hortifruti.service.backup.auth.GoogleAuthService;
import com.hortifruti.sl.hortifruti.support.RecordingHttpServer;
import com.hortifruti.sl.hortifruti.support.RecordingHttpServer.Resposta;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Comportamento de SEGURANÇA do {@code google-api-client} 2.9.4: redirecionamentos HTTP 3xx deixam
 * de ser seguidos automaticamente e a URL {@code Location} do upload resumable é validada
 * (https://github.com/googleapis/google-api-java-client/pull/2646). Nenhum fluxo do projeto depende
 * de redirect (as APIs Drive/Gmail e o endpoint de token do Google não redirecionam), então o
 * endurecimento não exige mudança de código; estes testes fixam o comportamento para que ele não
 * seja revertido em silêncio.
 *
 * <p>Diferente de {@link DriveClientCompatibilityTest}, estes testes NÃO passam no 2.8.1 (que
 * seguia redirects): documentam a mudança introduzida pela atualização.
 */
class GoogleApiClientHardeningTest {

  @TempDir Path tmp;

  RecordingHttpServer servidor;
  FolderManager folderManager;
  FileUploader fileUploader;

  @BeforeEach
  void setUp() throws IOException {
    servidor = RecordingHttpServer.iniciar();
    Credential credencial =
        new Credential(BearerToken.authorizationHeaderAccessMethod()).setAccessToken("tok");
    Drive drive =
        new Drive.Builder(new NetHttpTransport(), GsonFactory.getDefaultInstance(), credencial)
            .setRootUrl(servidor.url())
            .build();
    GoogleAuthService auth = mock(GoogleAuthService.class);
    when(auth.getDriveService()).thenReturn(drive);
    FileMetadataFactory metadata = new FileMetadataFactory();
    folderManager = new FolderManager(auth, new DriveQueryBuilder(), metadata);
    fileUploader = new FileUploader(auth, metadata);
  }

  @AfterEach
  void tearDown() {
    servidor.close();
  }

  @Test
  @DisplayName("Resposta 302 da API do Drive NÃO é seguida: vira BackupException (causa HTTP 302)")
  void redirectNaoESeguido() {
    servidor
        .enfileirar(Resposta.comHeader(302, "Location", servidor.url() + "outro-lugar"))
        .padrao(r -> Resposta.json(200, "{\"files\":[{\"id\":\"alcancado-por-redirect\"}]}"));

    assertThatThrownBy(() -> folderManager.getFolderId("X", null))
        .isInstanceOf(BackupException.class)
        .satisfies(
            e ->
                assertThat(e.getCause())
                    .isInstanceOfSatisfying(
                        HttpResponseException.class,
                        h -> assertThat(h.getStatusCode()).isEqualTo(302)));
    assertThat(servidor.requisicoes()).hasSize(1);
  }

  @Test
  @DisplayName("Location do upload com credenciais embutidas (user:senha@) é rejeitado")
  void uploadLocationComUserInfoRejeitado() throws IOException {
    Path csv = Files.writeString(tmp.resolve("b.csv"), "a,b\n");
    servidor
        .enfileirar(
            Resposta.comHeader(
                200,
                "Location",
                "http://usuario:senha@localhost:" + servidor.porta() + "/upload-session/1"))
        .padrao(r -> Resposta.json(200, "{\"id\":\"nao-deveria-chegar-aqui\"}"));

    assertThatThrownBy(() -> fileUploader.uploadFile(csv.toString(), "b.csv", null))
        .isInstanceOf(BackupException.class);
    assertThat(servidor.requisicoes()).hasSize(1);
  }

  @Test
  @DisplayName("Location do upload com esquema que não é http(s) é rejeitado")
  void uploadLocationComEsquemaInvalidoRejeitado() throws IOException {
    Path csv = Files.writeString(tmp.resolve("b.csv"), "a,b\n");
    servidor
        .enfileirar(Resposta.comHeader(200, "Location", "ftp://localhost/upload-session/1"))
        .padrao(r -> Resposta.json(200, "{\"id\":\"nao-deveria-chegar-aqui\"}"));

    assertThatThrownBy(() -> fileUploader.uploadFile(csv.toString(), "b.csv", null))
        .isInstanceOf(BackupException.class);
    assertThat(servidor.requisicoes()).hasSize(1);
  }
}
