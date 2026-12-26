package com.hortifruti.sl.hortifruti.service.user;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.hortifruti.sl.hortifruti.dto.user.ChangeOwnPasswordRequest;
import com.hortifruti.sl.hortifruti.dto.user.UserResponse;
import com.hortifruti.sl.hortifruti.exception.user.UserException;
import com.hortifruti.sl.hortifruti.mapper.user.UserMapper;
import com.hortifruti.sl.hortifruti.model.Role;
import com.hortifruti.sl.hortifruti.model.User;
import com.hortifruti.sl.hortifruti.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.crypto.password.PasswordEncoder;

/**
 * PEND-01: a troca da PRÓPRIA senha só altera a identidade autenticada. O {@code username} do corpo
 * nunca decide quem tem a senha alterada.
 */
class UserServiceChangeOwnPasswordTest {

  private final UserRepository users = mock(UserRepository.class);
  private final UserMapper mapper = mock(UserMapper.class);
  private final PasswordEncoder encoder = mock(PasswordEncoder.class);
  private final RefreshTokenService refreshTokens = mock(RefreshTokenService.class);
  private final UserService service = new UserService(users, mapper, encoder, refreshTokens);

  private User admin;
  private User outro;

  @BeforeEach
  void preparar() {
    admin =
        User.builder()
            .id(1L)
            .username("admin")
            .password("hash-antigo")
            .position("Gestor")
            .role(Role.MANAGER)
            .mustChangePassword(true)
            .build();
    outro =
        User.builder()
            .id(2L)
            .username("vitima")
            .password("hash-vitima")
            .position("Gestor")
            .role(Role.MANAGER)
            .mustChangePassword(false)
            .build();
    when(users.findByUsername("admin")).thenReturn(admin);
    when(users.findByUsername("vitima")).thenReturn(outro);
    when(users.save(any(User.class))).thenAnswer(i -> i.getArgument(0));
    when(encoder.encode("NovaSenha@99")).thenReturn("hash-novo");
    when(mapper.toUserResponse(any(User.class)))
        .thenAnswer(
            i -> {
              User u = i.getArgument(0);
              return new UserResponse(u.getId(), u.getUsername(), u.getPosition(), u.getRole());
            });
  }

  @Test
  @DisplayName(
      "Usuário autenticado troca a própria senha: codifica, limpa a flag e derruba sessões")
  void trocaDaPropriaSenha() {
    UserResponse r =
        service.changeOwnPassword("admin", new ChangeOwnPasswordRequest("admin", "NovaSenha@99"));

    assertThat(r.username()).isEqualTo("admin");
    assertThat(admin.getPassword()).isEqualTo("hash-novo");
    assertThat(admin.isMustChangePassword()).isFalse();
    verify(refreshTokens).revokeAllForUser(1L);
    verify(users).save(admin);
  }

  @Test
  @DisplayName("Sem username no corpo (contrato novo): vale a identidade autenticada")
  void semUsernameNoCorpo() {
    service.changeOwnPassword("admin", new ChangeOwnPasswordRequest(null, "NovaSenha@99"));
    assertThat(admin.getPassword()).isEqualTo("hash-novo");

    when(encoder.encode("OutraSenha@1")).thenReturn("hash-2");
    service.changeOwnPassword("admin", new ChangeOwnPasswordRequest("   ", "OutraSenha@1"));
    assertThat(admin.getPassword()).isEqualTo("hash-2");
  }

  @Test
  @DisplayName("Username de OUTRO usuário no corpo: 403 e nada é alterado nem revogado")
  void usernameDeTerceiroERecusado() {
    assertThatThrownBy(
            () ->
                service.changeOwnPassword(
                    "admin", new ChangeOwnPasswordRequest("vitima", "NovaSenha@99")))
        .isInstanceOf(AccessDeniedException.class);

    assertThat(outro.getPassword()).isEqualTo("hash-vitima");
    assertThat(admin.getPassword()).isEqualTo("hash-antigo");
    assertThat(admin.isMustChangePassword()).isTrue();
    verify(users, never()).save(any(User.class));
    verifyNoInteractions(refreshTokens);
    verifyNoInteractions(encoder);
  }

  @Test
  @DisplayName("Username adulterado (caixa/espaços) também não identifica terceiros")
  void usernameAdulterado() {
    for (String forjado : new String[] {"VITIMA", " vitima", "vitima ", "admin ", "ADMIN"}) {
      assertThatThrownBy(
              () ->
                  service.changeOwnPassword(
                      "admin", new ChangeOwnPasswordRequest(forjado, "NovaSenha@99")))
          .as(forjado)
          .isInstanceOf(AccessDeniedException.class);
    }
    verify(users, never()).save(any(User.class));
  }

  @Test
  @DisplayName("Sem identidade autenticada: recusado")
  void semAutenticacao() {
    for (String ninguem : new String[] {null, "", "   "}) {
      assertThatThrownBy(
              () ->
                  service.changeOwnPassword(
                      ninguem, new ChangeOwnPasswordRequest("admin", "NovaSenha@99")))
          .isInstanceOf(AccessDeniedException.class);
    }
    verify(users, never()).save(any(User.class));
  }

  @Test
  @DisplayName("Senha fora de 8–20 caracteres é rejeitada e NADA muda (flag e sessões preservadas)")
  void senhaInvalida() {
    for (String ruim : new String[] {"curta", "1234567", "   curta   ", "x".repeat(21)}) {
      assertThatThrownBy(
              () -> service.changeOwnPassword("admin", new ChangeOwnPasswordRequest(null, ruim)))
          .as(ruim)
          .isInstanceOf(UserException.class)
          .hasMessageContaining("entre 8 e 20");
    }
    assertThat(admin.getPassword()).isEqualTo("hash-antigo");
    assertThat(admin.isMustChangePassword()).isTrue();
    verify(refreshTokens, never()).revokeAllForUser(anyLong());
    verify(users, never()).save(any(User.class));
  }

  @Test
  @DisplayName("Aplica trim antes de validar e codificar (8–20 conta sem as pontas)")
  void trimNaSenha() {
    when(encoder.encode("12345678")).thenReturn("hash-8");

    service.changeOwnPassword("admin", new ChangeOwnPasswordRequest(null, "  12345678  "));

    assertThat(admin.getPassword()).isEqualTo("hash-8");
  }

  @Test
  @DisplayName("Usuário autenticado que não existe mais: erro de usuário, sem efeitos")
  void usuarioInexistente() {
    when(users.findByUsername("fantasma")).thenReturn(null);

    assertThatThrownBy(
            () ->
                service.changeOwnPassword(
                    "fantasma", new ChangeOwnPasswordRequest(null, "NovaSenha@99")))
        .isInstanceOf(UserException.class)
        .hasMessage("Usuário não encontrado");
    verify(users, never()).save(any(User.class));
  }
}
