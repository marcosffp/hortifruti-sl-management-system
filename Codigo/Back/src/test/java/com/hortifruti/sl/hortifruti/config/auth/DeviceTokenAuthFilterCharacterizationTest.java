package com.hortifruti.sl.hortifruti.config.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.hortifruti.sl.hortifruti.model.Role;
import com.hortifruti.sl.hortifruti.model.User;
import com.hortifruti.sl.hortifruti.model.device.DispositivoVinculado;
import com.hortifruti.sl.hortifruti.repository.UserRepository;
import com.hortifruti.sl.hortifruti.repository.device.DispositivoVinculadoRepository;
import com.hortifruti.sl.hortifruti.service.device.DispositivoVinculadoService;
import com.hortifruti.sl.hortifruti.service.realtime.RealtimeNotificationRegistry;
import com.hortifruti.sl.hortifruti.util.BrazilTime;
import jakarta.servlet.FilterChain;
import jakarta.servlet.http.Cookie;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * Caracterização do filtro de autenticação por dispositivo vinculado: o filtro REAL, com o service
 * REAL de dispositivos (repositórios simulados). Prova que o dispositivo só recebe {@code
 * ROLE_DEVICE_CAPTURE} (nunca a role do usuário), que cookie ausente é transparente e que o limite
 * por dispositivo (15/min) responde 429.
 */
class DeviceTokenAuthFilterCharacterizationTest {

  private DispositivoVinculadoRepository dispositivos;
  private UserRepository users;
  private TokenHasher hasher;
  private DeviceTokenAuthFilter filter;
  private FilterChain chain;

  @BeforeEach
  void preparar() {
    SecurityContextHolder.clearContext();
    dispositivos = mock(DispositivoVinculadoRepository.class);
    users = mock(UserRepository.class);
    hasher = new TokenHasher();
    var service =
        new DispositivoVinculadoService(
            dispositivos, mock(RealtimeNotificationRegistry.class), hasher);
    ReflectionTestUtils.setField(service, "inatividadeMaxDias", 90L);
    filter = new DeviceTokenAuthFilter(service, users);
    chain = mock(FilterChain.class);
  }

  @AfterEach
  void limpar() {
    SecurityContextHolder.clearContext();
  }

  private MockHttpServletRequest comCookie(String valor) {
    MockHttpServletRequest req = new MockHttpServletRequest("POST", "/api/notas/captura");
    if (valor != null) {
      req.setCookies(new Cookie("device_token", valor));
    }
    return req;
  }

  private void dispositivoValido(String token, long dispositivoId, long userId) {
    DispositivoVinculado d =
        DispositivoVinculado.builder()
            .id(dispositivoId)
            .userId(userId)
            .nomeDispositivo("Celular")
            .tokenHash(hasher.hash(token))
            .pareadoEm(BrazilTime.now().minusDays(1))
            .build();
    when(dispositivos.findByTokenHashAndRevogadoEmIsNull(hasher.hash(token)))
        .thenReturn(Optional.of(d));
  }

  @Test
  void semCookieEhTransparenteENaoAutentica() throws Exception {
    MockHttpServletResponse res = new MockHttpServletResponse();
    MockHttpServletRequest req = comCookie(null);

    filter.doFilter(req, res, chain);

    verify(chain).doFilter(req, res);
    assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
    assertThat(res.getStatus()).isEqualTo(200);
  }

  @Test
  void tokenValidoAutenticaComoUsuarioSomenteComRoleDeCapturaEDetalhesDoDispositivo()
      throws Exception {
    User dono = User.builder().id(3L).username("ana").role(Role.MANAGER).build();
    dispositivoValido("tok", 9L, 3L);
    when(users.findById(3L)).thenReturn(Optional.of(dono));
    MockHttpServletResponse res = new MockHttpServletResponse();
    MockHttpServletRequest req = comCookie("tok");

    filter.doFilter(req, res, chain);

    Authentication auth = SecurityContextHolder.getContext().getAuthentication();
    assertThat(auth.getPrincipal()).isSameAs(dono);
    assertThat(auth.getDetails()).isEqualTo(9L);
    assertThat(auth.getAuthorities())
        .extracting("authority")
        .containsExactly("ROLE_DEVICE_CAPTURE");
    verify(chain).doFilter(req, res);
  }

  @Test
  void tokenInvalidoResponde401ENaoSegueACadeia() throws Exception {
    when(dispositivos.findByTokenHashAndRevogadoEmIsNull(any())).thenReturn(Optional.empty());
    MockHttpServletResponse res = new MockHttpServletResponse();

    filter.doFilter(comCookie("ruim"), res, chain);

    assertThat(res.getStatus()).isEqualTo(401);
    assertThat(res.getContentType()).startsWith("application/json");
    // Corpo padrão da cadeia de segurança + alias legado "erro" (mesmo valor de antes).
    assertThat(res.getContentAsString())
        .contains("\"error\":\"Erro de Token\"")
        .contains("\"message\":\"Dispositivo não vinculado ou token inválido.\"")
        .contains("\"erro\":\"Dispositivo não vinculado ou token inválido.\"");
    verify(chain, never()).doFilter(any(), any());
    assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
  }

  @Test
  void usuarioDoDispositivoInexistenteResponde401() throws Exception {
    dispositivoValido("tok", 9L, 3L);
    when(users.findById(3L)).thenReturn(Optional.empty());
    MockHttpServletResponse res = new MockHttpServletResponse();

    filter.doFilter(comCookie("tok"), res, chain);

    assertThat(res.getStatus()).isEqualTo(401);
    verify(chain, never()).doFilter(any(), any());
  }

  @Test
  void aDecimaSextaRequisicaoNoMinutoDoMesmoDispositivoResponde429() throws Exception {
    dispositivoValido("tok", 9L, 3L);
    when(users.findById(3L))
        .thenReturn(Optional.of(User.builder().id(3L).username("ana").role(Role.EMPLOYEE).build()));

    for (int i = 0; i < 15; i++) {
      MockHttpServletResponse ok = new MockHttpServletResponse();
      filter.doFilter(comCookie("tok"), ok, chain);
      assertThat(ok.getStatus()).isEqualTo(200);
    }
    MockHttpServletResponse bloqueada = new MockHttpServletResponse();
    filter.doFilter(comCookie("tok"), bloqueada, chain);

    assertThat(bloqueada.getStatus()).isEqualTo(429);
    assertThat(bloqueada.getContentAsString())
        .contains("\"error\":\"Muitas Requisições\"")
        .contains("\"message\":\"Muitas requisições deste dispositivo. Aguarde um minuto.\"")
        .contains("\"erro\":\"Muitas requisições deste dispositivo. Aguarde um minuto.\"");
  }
}
