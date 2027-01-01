package com.hortifruti.sl.hortifruti.config.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.auth0.jwt.JWT;
import com.auth0.jwt.algorithms.Algorithm;
import com.hortifruti.sl.hortifruti.config.auth.TokenConfiguration.ValidatedToken;
import com.hortifruti.sl.hortifruti.exception.auth.TokenException;
import com.hortifruti.sl.hortifruti.model.AuthenticatedUser;
import com.hortifruti.sl.hortifruti.model.Role;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * Fixa o contrato do {@link TokenConfiguration} sobre a biblioteca java-jwt: emissão, assinatura,
 * emissor, expiração, token malformado, claim ausente e {@code exp} fora do intervalo
 * representável. Toda falha de validação vira {@link TokenException} com a mesma mensagem genérica
 * (sem vazar a causa interna), que o {@code SecurityFilter} converte em 401.
 */
class TokenConfigurationTest {

  private static final String SEGREDO = "segredo-de-teste-0123456789abcdef0123456789abcdef";
  private static final String MENSAGEM_GENERICA =
      "O token fornecido é inválido ou expirou. Por favor, faça login novamente.";

  private TokenBlocklist blocklist;
  private TokenConfiguration tokens;

  @BeforeEach
  void setUp() {
    blocklist = new TokenBlocklist();
    tokens = new TokenConfiguration(blocklist);
    ReflectionTestUtils.setField(tokens, "secretKey", SEGREDO);
    ReflectionTestUtils.setField(tokens, "minutosExpiracao", 60L);
    tokens.init();
  }

  private static AuthenticatedUser usuario(String versao) {
    return new AuthenticatedUser() {
      @Override
      public Long getId() {
        return 7L;
      }

      @Override
      public String getUsername() {
        return "ana@x.com";
      }

      @Override
      public Role getRole() {
        return Role.EMPLOYEE;
      }

      @Override
      public boolean isMustChangePassword() {
        return false;
      }

      @Override
      public String getCredentialVersion() {
        return versao;
      }
    };
  }

  private static String b64(String json) {
    return Base64.getUrlEncoder()
        .withoutPadding()
        .encodeToString(json.getBytes(StandardCharsets.UTF_8));
  }

  /**
   * Monta um JWT HS256 à mão, com assinatura válida, para payloads que a API não deixaria criar.
   */
  private static String hs256(String payloadJson, String segredo) throws Exception {
    String corpo = b64("{\"alg\":\"HS256\",\"typ\":\"JWT\"}") + "." + b64(payloadJson);
    Mac mac = Mac.getInstance("HmacSHA256");
    mac.init(new SecretKeySpec(segredo.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
    byte[] assinatura = mac.doFinal(corpo.getBytes(StandardCharsets.US_ASCII));
    return corpo + "." + Base64.getUrlEncoder().withoutPadding().encodeToString(assinatura);
  }

  private void assertRecusado(String token) {
    assertThatThrownBy(() -> tokens.validate(token))
        .isInstanceOf(TokenException.class)
        .hasMessage(MENSAGEM_GENERICA);
  }

  @Test
  @DisplayName("Token emitido é válido e devolve o dono e a versão da credencial")
  void tokenValido() {
    String token = tokens.generateToken(usuario("v1"));

    ValidatedToken validado = tokens.validate(token);

    assertThat(validado.subject()).isEqualTo("ana@x.com");
    assertThat(validado.credentialVersion()).isEqualTo("v1");
    assertThat(JWT.decode(token).getAlgorithm()).isEqualTo("HS256");
    assertThat(JWT.decode(token).getIssuer()).isEqualTo("auth");
    assertThat(JWT.decode(token).getClaim("role").asString()).isEqualTo("ROLE_EMPLOYEE");
    assertThat(JWT.decode(token).getClaim("id").asLong()).isEqualTo(7L);
    assertThat(JWT.decode(token).getExpiresAtAsInstant()).isAfter(Instant.now());
    assertThat(tokens.getExpirationSeconds()).isEqualTo(3600);
  }

  @Test
  @DisplayName("Token expirado é recusado com a mensagem genérica")
  void tokenExpirado() {
    String expirado =
        JWT.create()
            .withIssuer("auth")
            .withSubject("ana@x.com")
            .withExpiresAt(Date.from(Instant.now().minusSeconds(60)))
            .sign(Algorithm.HMAC256(SEGREDO));

    assertRecusado(expirado);
  }

  @Test
  @DisplayName(
      "Assinatura de outro segredo, payload adulterado e algoritmo diferente são recusados")
  void assinaturaInvalida() throws Exception {
    long exp = Instant.now().plusSeconds(600).getEpochSecond();
    String corpo = "{\"iss\":\"auth\",\"sub\":\"ana@x.com\",\"exp\":" + exp + "}";

    assertRecusado(hs256(corpo, "outro-segredo-qualquer-0123456789abcdef"));

    String valido = hs256(corpo, SEGREDO);
    String[] partes = valido.split("\\.");
    String adulterado =
        partes[0]
            + "."
            + b64("{\"iss\":\"auth\",\"sub\":\"admin@x.com\",\"exp\":" + exp + "}")
            + "."
            + partes[2];
    assertRecusado(adulterado);

    String hs512 =
        JWT.create()
            .withIssuer("auth")
            .withSubject("ana@x.com")
            .withExpiresAt(Instant.now().plusSeconds(600))
            .sign(Algorithm.HMAC512(SEGREDO));
    assertRecusado(hs512);
  }

  @Test
  @DisplayName("Token sem assinatura (alg none) é recusado")
  void algNone() {
    long exp = Instant.now().plusSeconds(600).getEpochSecond();
    String semAssinatura =
        b64("{\"alg\":\"none\",\"typ\":\"JWT\"}")
            + "."
            + b64("{\"iss\":\"auth\",\"sub\":\"ana@x.com\",\"exp\":" + exp + "}")
            + ".";

    assertRecusado(semAssinatura);
  }

  @Test
  @DisplayName("Emissor diferente é recusado")
  void emissorDiferente() {
    String token =
        JWT.create()
            .withIssuer("outro")
            .withSubject("ana@x.com")
            .withExpiresAt(Instant.now().plusSeconds(600))
            .sign(Algorithm.HMAC256(SEGREDO));

    assertRecusado(token);
  }

  @ParameterizedTest(name = "token malformado [{0}]")
  @ValueSource(
      strings = {
        "",
        " ",
        "abc",
        "a.b",
        "a.b.c",
        "a.b.c.d",
        "....",
        "eyJhbGciOiJIUzI1NiJ9.e30",
        "eyJhbGciOiJIUzI1NiJ9.!!!.assinatura",
        "eyJhbGciOiJIUzI1NiJ9.bm9fanNvbg.assinatura"
      })
  void malformado(String token) {
    assertRecusado(token);
  }

  @Test
  @DisplayName("exp fora do intervalo representável, com assinatura válida, vira TokenException")
  void expForaDoIntervalo() throws Exception {
    for (String exp :
        new String[] {"99999999999999999", "9223372036854775807", "-9999999999999999"}) {
      String token = hs256("{\"iss\":\"auth\",\"sub\":\"ana@x.com\",\"exp\":" + exp + "}", SEGREDO);

      assertThatThrownBy(() -> tokens.validate(token))
          .as("exp=%s", exp)
          .isInstanceOf(TokenException.class)
          .hasMessage(MENSAGEM_GENERICA);
    }
  }

  @Test
  @DisplayName("exp não numérico ou nulo não vaza exceção interna")
  void expInvalido() throws Exception {
    for (String exp : new String[] {"\"amanha\"", "1.5e400", "null", "[1]", "{\"a\":1}"}) {
      String token = hs256("{\"iss\":\"auth\",\"sub\":\"ana@x.com\",\"exp\":" + exp + "}", SEGREDO);

      assertThatCode(
              () -> {
                try {
                  tokens.validate(token);
                } catch (TokenException esperado) {
                  assertThat(esperado.getMessage()).isEqualTo(MENSAGEM_GENERICA);
                }
              })
          .as("exp=%s", exp)
          .doesNotThrowAnyException();
    }
  }

  @Test
  @DisplayName(
      "Claim de versão da credencial ausente ou diferente é recusado em assertCredentialCurrent")
  void versaoDaCredencial() throws Exception {
    long exp = Instant.now().plusSeconds(600).getEpochSecond();
    String semCv = hs256("{\"iss\":\"auth\",\"sub\":\"ana@x.com\",\"exp\":" + exp + "}", SEGREDO);

    ValidatedToken antigo = tokens.validate(semCv);
    assertThat(antigo.credentialVersion()).isNull();
    assertThatThrownBy(() -> tokens.assertCredentialCurrent(antigo, usuario("v1")))
        .isInstanceOf(TokenException.class)
        .hasMessage(MENSAGEM_GENERICA);

    ValidatedToken emitido = tokens.validate(tokens.generateToken(usuario("v1")));
    assertThatCode(() -> tokens.assertCredentialCurrent(emitido, usuario("v1")))
        .doesNotThrowAnyException();
    assertThatThrownBy(() -> tokens.assertCredentialCurrent(emitido, usuario("v2")))
        .isInstanceOf(TokenException.class)
        .hasMessage(MENSAGEM_GENERICA);
  }

  @Test
  @DisplayName("Token revogado é recusado; revogar token inválido não lança")
  void revogacao() {
    String token = tokens.generateToken(usuario("v1"));
    tokens.validate(token);

    tokens.revokeToken(token);

    assertRecusado(token);
    assertThatCode(() -> tokens.revokeToken("lixo")).doesNotThrowAnyException();
    assertThatCode(() -> tokens.revokeToken(null)).doesNotThrowAnyException();
  }
}
