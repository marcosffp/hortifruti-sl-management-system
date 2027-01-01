package com.hortifruti.sl.hortifruti.service.googleauth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

import com.google.api.client.auth.oauth2.TokenResponseException;
import com.google.api.client.http.GenericUrl;
import com.google.api.client.http.javanet.NetHttpTransport;
import com.google.api.client.json.gson.GsonFactory;
import com.google.api.client.testing.http.MockHttpTransport;
import com.google.api.client.testing.http.MockLowLevelHttpResponse;
import com.hortifruti.sl.hortifruti.exception.BackupException;
import java.io.File;
import java.util.Base64;
import org.junit.jupiter.api.Test;

/**
 * Pontos de googleauth que lançam {@code BackupException} (tipo, mensagens e cause), antes da Etapa
 * 2.1-e. O sentinel {@code AUTHORIZATION_REQUIRED:} é tratado em backup e notification: aqui só se
 * fixa o que a camada de credenciais lança.
 */
class GoogleAuthBackupExceptionCharacterizationTest {

  private static String chave() {
    return Base64.getEncoder().encodeToString(new byte[32]);
  }

  @Test
  void criptografiaFazIdaEVolta() {
    TokenEncryptionService s = new TokenEncryptionService(chave());
    byte[] cifrado = s.encrypt("segredo".getBytes());
    assertThat(cifrado).isNotEqualTo("segredo".getBytes());
    assertThat(s.decrypt(cifrado)).isEqualTo("segredo".getBytes());
  }

  @Test
  void descriptografarDadoCorrompidoLancaBackupExceptionComCausa() {
    TokenEncryptionService s = new TokenEncryptionService(chave());
    byte[] cifrado = s.encrypt("segredo".getBytes());
    cifrado[cifrado.length - 1] ^= 1;

    assertThatThrownBy(() -> s.decrypt(cifrado))
        .isInstanceOf(BackupException.class)
        .hasMessage("Erro ao descriptografar credencial do Google.")
        .hasCauseInstanceOf(java.security.GeneralSecurityException.class);
  }

  @Test
  void arquivoDeCredenciaisInexistenteLancaBackupException() {
    CredentialManager cm =
        new CredentialManager(
            mock(TokenValidator.class),
            mock(TokenExceptionHandler.class),
            mock(DatabaseDataStoreFactory.class));
    CredentialConfig config =
        CredentialConfig.builder()
            .applicationName("x")
            .redirectUri("http://r")
            .credentialsFile(new File("/nao/existe/credentials.json"))
            .authOrigin("backup")
            .build();

    assertThatThrownBy(() -> cm.getCredentials(new NetHttpTransport(), config))
        .isInstanceOf(BackupException.class)
        .hasMessage("Arquivo de credenciais não encontrado.");
  }

  @Test
  void erroDeTokenQueNaoEInvalidGrantViraBackupExceptionComCausa() throws Exception {
    TokenExceptionHandler h = new TokenExceptionHandler(mock(DatabaseDataStoreFactory.class));
    TokenResponseException e = tokenError("server_error");

    assertThatThrownBy(() -> h.handleTokenException(e, new NetHttpTransport(), null))
        .isInstanceOf(BackupException.class)
        .hasMessage("Erro de autenticação no Google Drive.")
        .hasCause(e);
  }

  private static TokenResponseException tokenError(String codigo) throws Exception {
    MockHttpTransport transport =
        new MockHttpTransport.Builder()
            .setLowLevelHttpResponse(
                new MockLowLevelHttpResponse()
                    .setStatusCode(400)
                    .setContentType("application/json")
                    .setContent("{\"error\":\"" + codigo + "\"}"))
            .build();
    var req = transport.createRequestFactory().buildGetRequest(new GenericUrl("http://x"));
    req.setThrowExceptionOnExecuteError(false);
    return TokenResponseException.from(GsonFactory.getDefaultInstance(), req.execute());
  }
}
