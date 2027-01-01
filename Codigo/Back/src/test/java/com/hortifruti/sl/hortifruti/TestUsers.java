package com.hortifruti.sl.hortifruti;

import com.hortifruti.sl.hortifruti.model.AuthenticatedUser;
import com.hortifruti.sl.hortifruti.model.Role;

/** Usuários autenticados fictícios para testes de operações. */
public final class TestUsers {

  private TestUsers() {}

  public static AuthenticatedUser user(long id, String username, Role role) {
    return new AuthenticatedUser() {
      @Override
      public Long getId() {
        return id;
      }

      @Override
      public String getUsername() {
        return username;
      }

      @Override
      public Role getRole() {
        return role;
      }

      @Override
      public boolean isMustChangePassword() {
        return false;
      }

      @Override
      public String getCredentialVersion() {
        return "v1";
      }
    };
  }

  public static AuthenticatedUser manager() {
    return user(1L, "gerente", Role.MANAGER);
  }

  public static AuthenticatedUser employee() {
    return user(2L, "funcionario", Role.EMPLOYEE);
  }

  public static AuthenticatedUser otherEmployee() {
    return user(3L, "outro", Role.EMPLOYEE);
  }
}
