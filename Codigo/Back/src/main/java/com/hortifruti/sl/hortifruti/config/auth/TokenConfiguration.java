package com.hortifruti.sl.hortifruti.config.auth;

import com.auth0.jwt.JWT;
import com.auth0.jwt.algorithms.Algorithm;
import com.auth0.jwt.interfaces.DecodedJWT;
import com.hortifruti.sl.hortifruti.exception.auth.TokenException;
import com.hortifruti.sl.hortifruti.model.AuthenticatedUser;
import jakarta.annotation.PostConstruct;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class TokenConfiguration {

  /**
   * Mesmo fuso já usado em {@code spring.jackson.time-zone} (application.properties) — {@link
   * ZoneId}, não um offset fixo como {@code "-03:00"}, para não quebrar silenciosamente se o
   * horário de verão for reinstituído no Brasil.
   */
  private static final ZoneId TIMEZONE = ZoneId.of("America/Sao_Paulo");

  private final TokenBlocklist tokenBlocklist;

  @Value("${jwt.secret}")
  private String secretKey;

  @Value("${jwt.expiration-minutes:60}")
  private long minutosExpiracao;

  private Algorithm algoritmo;

  @PostConstruct
  public void init() {
    algoritmo = Algorithm.HMAC256(secretKey);
  }

  /** Claim com a versão da credencial (ver {@link AuthenticatedUser#getCredentialVersion()}). */
  static final String CREDENTIAL_CLAIM = "cv";

  /** Resultado de uma validação bem-sucedida: quem é o dono e com qual credencial foi emitido. */
  public record ValidatedToken(String subject, String credentialVersion) {}

  public String generateToken(AuthenticatedUser user) {
    try {
      return JWT.create()
          .withIssuer("auth")
          .withSubject(user.getUsername())
          .withClaim("id", user.getId())
          .withClaim("role", "ROLE_" + user.getRole().name())
          .withClaim(CREDENTIAL_CLAIM, user.getCredentialVersion())
          .withExpiresAt(generateExpirationDate())
          .sign(algoritmo);
    } catch (Exception e) {
      throw new TokenException(
          "Ocorreu um erro ao gerar o token de acesso. Por favor, tente novamente mais tarde.", e);
    }
  }

  /**
   * Valida assinatura, emissor, expiração e blocklist. A conferência da credencial (troca de senha)
   * precisa do usuário atual e fica em {@link #assertCredentialCurrent}.
   */
  public ValidatedToken validate(String token) {
    if (tokenBlocklist.isRevoked(token)) {
      throw new TokenException(
          "O token fornecido é inválido ou expirou. Por favor, faça login novamente.");
    }

    try {
      DecodedJWT decoded = JWT.require(algoritmo).withIssuer("auth").build().verify(token);
      return new ValidatedToken(
          decoded.getSubject(), decoded.getClaim(CREDENTIAL_CLAIM).asString());

    } catch (Exception e) {
      throw new TokenException(
          "O token fornecido é inválido ou expirou. Por favor, faça login novamente.", e);
    }
  }

  /**
   * Recusa o token se a credencial do usuário mudou depois da emissão (troca de senha) ou se o
   * token não carrega a versão — tokens anteriores a este controle caem aqui uma única vez e o
   * cliente renova a sessão por {@code /auth/refresh}.
   */
  public void assertCredentialCurrent(ValidatedToken token, AuthenticatedUser user) {
    String emitida = token.credentialVersion();
    String atual = user.getCredentialVersion();
    if (emitida == null
        || !MessageDigest.isEqual(
            emitida.getBytes(StandardCharsets.UTF_8), atual.getBytes(StandardCharsets.UTF_8))) {
      throw new TokenException(
          "O token fornecido é inválido ou expirou. Por favor, faça login novamente.");
    }
  }

  /** Revoga o token imediatamente, mesmo que ele ainda não tenha expirado (usado no logout). */
  public void revokeToken(String token) {
    try {
      DecodedJWT decoded = JWT.require(algoritmo).withIssuer("auth").build().verify(token);
      tokenBlocklist.revoke(token, decoded.getExpiresAtAsInstant());
    } catch (Exception e) {
      // Token já inválido/expirado: nada a revogar.
    }
  }

  private Instant generateExpirationDate() {
    return ZonedDateTime.now(TIMEZONE).plusMinutes(minutosExpiracao).toInstant();
  }

  public long getExpirationSeconds() {
    return minutosExpiracao * 60;
  }
}
