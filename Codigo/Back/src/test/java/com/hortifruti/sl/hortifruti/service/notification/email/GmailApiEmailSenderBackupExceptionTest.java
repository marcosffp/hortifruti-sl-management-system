package com.hortifruti.sl.hortifruti.service.notification.email;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.google.api.client.auth.oauth2.BearerToken;
import com.google.api.client.auth.oauth2.Credential;
import com.google.api.client.http.javanet.NetHttpTransport;
import com.google.api.client.json.gson.GsonFactory;
import com.hortifruti.sl.hortifruti.config.Base64FileDecoder;
import com.hortifruti.sl.hortifruti.exception.BackupException;
import com.hortifruti.sl.hortifruti.exception.notification.NotificationException;
import com.hortifruti.sl.hortifruti.service.googleauth.CredentialManager;
import java.io.File;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * Como o envio pelo Gmail API traduz {@code BackupException} (vinda de googleauth) em {@code
 * NotificationException}. Antes da Etapa 2.1-e; a tradução não pode mudar.
 */
class GmailApiEmailSenderBackupExceptionTest {

  Base64FileDecoder decoder = mock(Base64FileDecoder.class);
  CredentialManager credentials = mock(CredentialManager.class);
  GmailApiEmailSender sender = new GmailApiEmailSender(decoder, credentials);

  GmailApiEmailSenderBackupExceptionTest() throws Exception {
    ReflectionTestUtils.setField(sender, "redirectUri", "http://r");
    ReflectionTestUtils.setField(sender, "senderAddress", "from@x");
    when(decoder.getGoogleDriveCredentialsFile()).thenReturn(new File("c.json"));
  }

  @Test
  void sentinelaDeAutorizacaoViraNotificationExceptionComALinkDeAutorizacao() throws Exception {
    Credential c =
        new Credential.Builder(BearerToken.authorizationHeaderAccessMethod())
            .setTransport(new NetHttpTransport())
            .setJsonFactory(GsonFactory.getDefaultInstance())
            .build()
            .setAccessToken("AUTHORIZATION_REQUIRED:https://auth/u");
    when(credentials.getCredentials(any(), any())).thenReturn(c);

    assertThatThrownBy(() -> sender.sendSimpleEmail("a@b.c", "s", "t"))
        .isInstanceOf(NotificationException.class)
        .hasMessage("Autorização do Gmail necessária: https://auth/u")
        .hasCauseInstanceOf(BackupException.class);
  }

  @Test
  void outraFalhaDeCredencialViraFalhaAoAutenticar() throws Exception {
    when(credentials.getCredentials(any(), any()))
        .thenThrow(new BackupException("Arquivo de credenciais não encontrado."));

    assertThatThrownBy(() -> sender.sendSimpleEmail("a@b.c", "s", "t"))
        .isInstanceOf(NotificationException.class)
        .hasMessage("Falha ao autenticar com o Gmail API: Arquivo de credenciais não encontrado.")
        .hasCauseInstanceOf(BackupException.class);
  }
}
