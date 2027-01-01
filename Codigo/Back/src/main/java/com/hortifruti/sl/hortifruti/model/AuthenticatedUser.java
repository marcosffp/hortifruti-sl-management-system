package com.hortifruti.sl.hortifruti.model;

/**
 * Identidade do usuário autenticado vista pela camada web e pelos services: só o que eles precisam
 * ler do principal do Spring Security. Existe para que controllers e services não dependam da
 * entidade JPA {@link User} (que é o principal real, ver {@code SecurityFilter}); {@code User} a
 * implementa. Não é DTO nem entidade — não tem estado de persistência.
 */
public interface AuthenticatedUser {

  Long getId();

  String getUsername();

  Role getRole();

  boolean isMustChangePassword();

  /**
   * Impressão digital da credencial atual (derivada do hash da senha, nunca a senha). Vai como
   * claim no JWT e é conferida a cada requisição: trocar a senha muda este valor e, com isso,
   * invalida todo access token emitido antes.
   */
  String getCredentialVersion();
}
