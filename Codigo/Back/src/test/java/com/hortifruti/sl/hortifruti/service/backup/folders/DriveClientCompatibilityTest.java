package com.hortifruti.sl.hortifruti.service.backup.folders;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.google.api.client.auth.oauth2.BearerToken;
import com.google.api.client.auth.oauth2.Credential;
import com.google.api.client.http.javanet.NetHttpTransport;
import com.google.api.client.json.gson.GsonFactory;
import com.google.api.services.drive.Drive;
import com.hortifruti.sl.hortifruti.exception.BackupException;
import com.hortifruti.sl.hortifruti.service.backup.auth.GoogleAuthService;
import com.hortifruti.sl.hortifruti.support.RecordingHttpServer;
import com.hortifruti.sl.hortifruti.support.RecordingHttpServer.Requisicao;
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
 * Caracteriza as operações do Google Drive que o projeto usa ({@code files().list()}, {@code
 * files().create()} de pasta e de arquivo com conteúdo), exercitando as classes de produção {@link
 * FolderManager} e {@link FileUploader} contra um servidor HTTP LOCAL (sem rede externa, sem
 * credenciais reais). Serve de rede de segurança para trocar a versão do {@code google-api-client}
 * e das revisões {@code google-api-services-drive}.
 *
 * <p>O {@link Drive} é construído como {@code GoogleAuthService} o constrói (mesmo {@code
 * NetHttpTransport}, {@code GsonFactory} e {@code Credential}); só a URL raiz muda.
 */
class DriveClientCompatibilityTest {

  @TempDir Path tmp;

  RecordingHttpServer servidor;
  FolderManager folderManager;
  FileUploader fileUploader;

  @BeforeEach
  void setUp() throws IOException {
    servidor = RecordingHttpServer.iniciar();
    Credential credencial =
        new Credential(BearerToken.authorizationHeaderAccessMethod()).setAccessToken("tok-drive");
    Drive drive =
        new Drive.Builder(new NetHttpTransport(), GsonFactory.getDefaultInstance(), credencial)
            .setApplicationName("Hortifruti SL Backup")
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

  private Path arquivoCsv(String conteudo) throws IOException {
    return Files.writeString(tmp.resolve("backup.csv"), conteudo);
  }

  // ------------------------------------------------------------------ pastas (files.list/create)

  @Test
  @DisplayName(
      "getFolderId devolve o id da primeira pasta e consulta com q/spaces/fields esperados")
  void getFolderIdEncontrada() {
    servidor.enfileirar(
        Resposta.json(200, "{\"files\":[{\"id\":\"pasta-1\",\"name\":\"Backups\"}]}"));

    String id = folderManager.getFolderId("Backups", "pai-9");

    assertThat(id).isEqualTo("pasta-1");
    Requisicao r = servidor.requisicoes().get(0);
    assertThat(r.metodo()).isEqualTo("GET");
    assertThat(r.caminho()).isEqualTo("/drive/v3/files");
    assertThat(r.header("Authorization")).isEqualTo("Bearer tok-drive");
    assertThat(r.uri()).contains("spaces=drive").contains("fields=files");
    String q = java.net.URLDecoder.decode(r.uri(), java.nio.charset.StandardCharsets.UTF_8);
    assertThat(q)
        .contains("mimeType='application/vnd.google-apps.folder'")
        .contains("name='Backups'")
        .contains("trashed=false")
        .contains("'pai-9' in parents");
  }

  @Test
  @DisplayName("getFolderId devolve null quando a lista vem vazia")
  void getFolderIdNaoEncontrada() {
    servidor.enfileirar(Resposta.json(200, "{\"files\":[]}"));

    assertThat(folderManager.getFolderId("Inexistente", null)).isNull();
  }

  @Test
  @DisplayName("createFolder envia o metadado de pasta (mimeType e parents) e devolve o id")
  void createFolder() {
    servidor.enfileirar(Resposta.json(200, "{\"id\":\"nova-1\"}"));

    String id = folderManager.createFolder("2026-12", "pai-9");

    assertThat(id).isEqualTo("nova-1");
    Requisicao r = servidor.requisicoes().get(0);
    assertThat(r.metodo()).isEqualTo("POST");
    assertThat(r.caminho()).isEqualTo("/drive/v3/files");
    assertThat(r.uri()).contains("fields=id");
    assertThat(r.corpo())
        .contains("\"name\":\"2026-12\"")
        .contains("application/vnd.google-apps.folder")
        .contains("pai-9");
  }

  @Test
  @DisplayName("Erro HTTP 403 do Drive vira BackupException (com a causa do Google)")
  void erroHttp403() {
    servidor.enfileirar(
        Resposta.json(
            403,
            "{\"error\":{\"code\":403,\"message\":\"Rate Limit Exceeded\","
                + "\"errors\":[{\"reason\":\"rateLimitExceeded\"}]}}"));

    assertThatThrownBy(() -> folderManager.getFolderId("X", null))
        .isInstanceOf(BackupException.class)
        .hasMessage("Erro ao verificar pasta no Google Drive.")
        .hasCauseInstanceOf(
            com.google.api.client.googleapis.json.GoogleJsonResponseException.class);
  }

  @Test
  @DisplayName("Erro HTTP 404 ao criar pasta vira BackupException")
  void erroHttp404AoCriarPasta() {
    servidor.enfileirar(
        Resposta.json(404, "{\"error\":{\"code\":404,\"message\":\"File not found\"}}"));

    assertThatThrownBy(() -> folderManager.createFolder("X", "pai-inexistente"))
        .isInstanceOf(BackupException.class)
        .hasMessage("Erro ao criar a pasta no Google Drive.");
  }

  @Test
  @DisplayName("Resposta 200 com JSON inválido não é aceita como sucesso")
  void jsonInvalido() {
    servidor.enfileirar(Resposta.json(200, "isto não é json"));

    assertThatThrownBy(() -> folderManager.getFolderId("X", null)).isInstanceOf(Exception.class);
  }

  @Test
  @DisplayName(
      "Resposta 200 sem o campo 'files': NPE preexistente do FolderManager (caracterização)")
  void respostaSemFiles() {
    servidor.enfileirar(Resposta.json(200, "{}"));

    // O Drive real sempre devolve "files" (lista, possivelmente vazia), então o caso é teórico.
    // Registra-se o comportamento atual (FileList.getFiles() == null -> NPE em FolderManager) para
    // que uma troca de versão do cliente que passe a devolver lista vazia seja percebida.
    assertThatThrownBy(() -> folderManager.getFolderId("X", null))
        .isInstanceOf(NullPointerException.class);
  }

  // ------------------------------------------------------------------ upload (files.create +
  // media)

  @Test
  @DisplayName("Upload usa sessão resumable: inicia (POST), envia o conteúdo (PUT) e devolve o id")
  void uploadResumable() throws IOException {
    Path csv = arquivoCsv("a,b\n1,2\n");
    servidor.enfileirar(
        Resposta.comHeader(200, "Location", servidor.url() + "upload-session/abc"),
        Resposta.json(200, "{\"id\":\"arquivo-1\"}"));

    String id = fileUploader.uploadFile(csv.toString(), "backup.csv", "pasta-1");

    assertThat(id).isEqualTo("arquivo-1");
    assertThat(servidor.requisicoes()).hasSize(2);

    Requisicao inicio = servidor.requisicoes().get(0);
    assertThat(inicio.metodo()).isEqualTo("POST");
    assertThat(inicio.caminho()).isEqualTo("/upload/drive/v3/files");
    assertThat(inicio.uri()).contains("uploadType=resumable").contains("fields=id");
    assertThat(inicio.header("Authorization")).isEqualTo("Bearer tok-drive");
    assertThat(inicio.header("X-Upload-Content-Type")).isEqualTo("text/csv");
    assertThat(inicio.corpo()).contains("\"name\":\"backup.csv\"").contains("pasta-1");

    Requisicao envio = servidor.requisicoes().get(1);
    assertThat(envio.metodo()).isEqualTo("PUT");
    assertThat(envio.caminho()).isEqualTo("/upload-session/abc");
    assertThat(envio.corpo()).isEqualTo("a,b\n1,2\n");
  }

  @Test
  @DisplayName("Falha ao iniciar o upload (403) vira BackupException")
  void uploadErroNoInicio() throws IOException {
    Path csv = arquivoCsv("x");
    servidor.enfileirar(Resposta.json(403, "{\"error\":{\"code\":403,\"message\":\"quota\"}}"));

    assertThatThrownBy(() -> fileUploader.uploadFile(csv.toString(), "backup.csv", null))
        .isInstanceOf(BackupException.class)
        .hasMessage("Erro ao fazer upload do arquivo para o Google Drive.");
  }

  @Test
  @DisplayName("Arquivo local inexistente: falha antes de qualquer chamada de rede")
  void uploadArquivoInexistente() {
    assertThatThrownBy(
            () -> fileUploader.uploadFile(tmp.resolve("nao-existe.csv").toString(), "x.csv", null))
        .isInstanceOf(BackupException.class)
        .hasMessage("Arquivo do backup não encontrado.");
    assertThat(servidor.requisicoes()).isEmpty();
  }

  // ------------------------------------------------------------------ timeouts

  @Test
  @DisplayName("Timeouts padrão do cliente: conexão 20 s e leitura 20 s (o projeto não os altera)")
  void timeoutsPadrao() throws IOException {
    Credential credencial =
        new Credential(BearerToken.authorizationHeaderAccessMethod()).setAccessToken("t");
    Drive drive =
        new Drive.Builder(new NetHttpTransport(), GsonFactory.getDefaultInstance(), credencial)
            .setRootUrl(servidor.url())
            .build();

    var req = drive.files().list().buildHttpRequest();

    assertThat(req.getConnectTimeout()).isEqualTo(20_000);
    assertThat(req.getReadTimeout()).isEqualTo(20_000);
  }
}
