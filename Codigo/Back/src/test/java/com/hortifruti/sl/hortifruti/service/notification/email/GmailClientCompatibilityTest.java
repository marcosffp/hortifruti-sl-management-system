package com.hortifruti.sl.hortifruti.service.notification.email;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.google.api.client.auth.oauth2.BearerToken;
import com.google.api.client.auth.oauth2.Credential;
import com.google.api.client.googleapis.json.GoogleJsonResponseException;
import com.google.api.client.http.javanet.NetHttpTransport;
import com.google.api.client.json.gson.GsonFactory;
import com.google.api.services.gmail.Gmail;
import com.google.api.services.gmail.model.Message;
import com.hortifruti.sl.hortifruti.support.RecordingHttpServer;
import com.hortifruti.sl.hortifruti.support.RecordingHttpServer.Requisicao;
import com.hortifruti.sl.hortifruti.support.RecordingHttpServer.Resposta;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Caracteriza o cliente do Gmail como o {@link GmailApiEmailSender} o usa ({@code
 * Gmail.Builder(transport, GsonFactory, credential)} e {@code users().messages().send("me",
 * message)}), contra um servidor HTTP LOCAL. Só a URL raiz muda em relação à produção; nada é
 * enviado de verdade. Cobre envio, erro 403/429 do Gmail (mapeado pelo sender para {@code
 * NotificationException}), resposta inválida e timeouts padrão.
 */
class GmailClientCompatibilityTest {

  RecordingHttpServer servidor;
  Gmail gmail;

  @BeforeEach
  void setUp() throws IOException {
    servidor = RecordingHttpServer.iniciar();
    Credential credencial =
        new Credential(BearerToken.authorizationHeaderAccessMethod()).setAccessToken("tok-gmail");
    gmail =
        new Gmail.Builder(new NetHttpTransport(), GsonFactory.getDefaultInstance(), credencial)
            .setApplicationName("Hortifruti SL Notificacoes")
            .setRootUrl(servidor.url())
            .build();
  }

  @AfterEach
  void tearDown() {
    servidor.close();
  }

  private static Message mensagem(String mime) {
    return new Message()
        .setRaw(Base64.getUrlEncoder().encodeToString(mime.getBytes(StandardCharsets.UTF_8)));
  }

  @Test
  @DisplayName(
      "send('me') faz POST em /gmail/v1/users/me/messages/send com {\"raw\": ...} e Bearer")
  void envio() throws IOException {
    servidor.enfileirar(Resposta.json(200, "{\"id\":\"msg-1\",\"threadId\":\"th-1\"}"));

    Message resposta =
        gmail.users().messages().send("me", mensagem("Subject: oi\r\n\r\ncorpo")).execute();

    assertThat(resposta.getId()).isEqualTo("msg-1");
    assertThat(resposta.getThreadId()).isEqualTo("th-1");
    Requisicao r = servidor.requisicoes().get(0);
    assertThat(r.metodo()).isEqualTo("POST");
    assertThat(r.caminho()).isEqualTo("/gmail/v1/users/me/messages/send");
    assertThat(r.header("Authorization")).isEqualTo("Bearer tok-gmail");
    assertThat(r.corpo()).startsWith("{\"raw\":\"").contains("U3ViamVjdDogb2k");
  }

  @Test
  @DisplayName("Erro 403 do Gmail: GoogleJsonResponseException com o detalhe usado pelo sender")
  void erro403() {
    servidor.enfileirar(
        Resposta.json(
            403,
            "{\"error\":{\"code\":403,\"message\":\"Gmail API has not been used in project\","
                + "\"errors\":[{\"reason\":\"accessNotConfigured\"}]}}"));

    assertThatThrownBy(() -> gmail.users().messages().send("me", mensagem("x")).execute())
        .isInstanceOfSatisfying(
            GoogleJsonResponseException.class,
            e -> {
              assertThat(e.getStatusCode()).isEqualTo(403);
              assertThat(e.getDetails().getMessage()).contains("Gmail API has not been used");
            });
  }

  @Test
  @DisplayName(
      "Erro 429 (limite de envio) também é GoogleJsonResponseException, sem retry automático")
  void erro429() {
    servidor.enfileirar(
        Resposta.json(429, "{\"error\":{\"code\":429,\"message\":\"User-rate limit exceeded\"}}"));

    assertThatThrownBy(() -> gmail.users().messages().send("me", mensagem("x")).execute())
        .isInstanceOfSatisfying(
            GoogleJsonResponseException.class, e -> assertThat(e.getStatusCode()).isEqualTo(429));
    assertThat(servidor.requisicoes()).hasSize(1);
  }

  @Test
  @DisplayName("Resposta 200 com corpo que não é JSON não é aceita como sucesso")
  void respostaInvalida() {
    servidor.enfileirar(Resposta.json(200, "<html>nao e json</html>"));

    assertThatThrownBy(() -> gmail.users().messages().send("me", mensagem("x")).execute())
        .isInstanceOf(Exception.class);
  }

  @Test
  @DisplayName(
      "Timeouts padrão do cliente Gmail: conexão 20 s e leitura 20 s (o projeto não os altera)")
  void timeoutsPadrao() throws IOException {
    var req = gmail.users().messages().send("me", mensagem("x")).buildHttpRequest();

    assertThat(req.getConnectTimeout()).isEqualTo(20_000);
    assertThat(req.getReadTimeout()).isEqualTo(20_000);
  }
}
