package com.hortifruti.sl.hortifruti.service.user;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.hortifruti.sl.hortifruti.config.auth.TokenHasher;
import com.hortifruti.sl.hortifruti.exception.auth.TokenException;
import com.hortifruti.sl.hortifruti.model.User;
import com.hortifruti.sl.hortifruti.model.user.RefreshToken;
import com.hortifruti.sl.hortifruti.repository.UserRepository;
import com.hortifruti.sl.hortifruti.repository.user.RefreshTokenRepository;
import com.hortifruti.sl.hortifruti.support.RecordingTransactionManager;
import com.hortifruti.sl.hortifruti.util.BrazilTime;
import java.time.LocalDateTime;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.annotation.EnableTransactionManagement;

/**
 * TESTE DE CARACTERIZAÇÃO (Etapa 0) de {@link RefreshTokenService#rotate} com proxy
 * {@code @Transactional} REAL (sem banco). Verifica a afirmação central de AUD-001: a revogação em
 * massa de refresh tokens é emitida e, logo em seguida, a transação sofre ROLLBACK porque o método
 * lança {@link TokenException} (RuntimeException).
 *
 * <p>Como o repositório é mock, o que se prova aqui é a SEQUÊNCIA (revokeAll chamado → exceção →
 * ROLLBACK). Que o UPDATE desfeito de fato desapareça do MySQL é consequência direta dessa
 * sequência, mas só um teste com banco real a demonstraria ponta a ponta (HIPÓTESE residual).
 */
class RefreshTokenServiceCharacterizationTest {

  @Configuration
  @EnableTransactionManagement(proxyTargetClass = true)
  static class TxConfig {
    @Bean
    RecordingTransactionManager transactionManager() {
      return new RecordingTransactionManager();
    }
  }

  private AnnotationConfigApplicationContext ctx;
  private RefreshTokenRepository refreshTokenRepository;
  private UserRepository userRepository;
  private TokenHasher tokenHasher;
  private RefreshTokenService service;
  private RecordingTransactionManager tm;

  @BeforeEach
  void setUp() {
    refreshTokenRepository = mock(RefreshTokenRepository.class);
    userRepository = mock(UserRepository.class);
    tokenHasher = mock(TokenHasher.class);
    when(tokenHasher.hash(any())).thenAnswer(inv -> "hash(" + inv.getArgument(0) + ")");
    when(tokenHasher.generateOpaqueToken()).thenReturn("novo-token");

    ctx = new AnnotationConfigApplicationContext();
    ctx.register(TxConfig.class);
    ctx.registerBean(
        RefreshTokenService.class,
        () -> {
          RefreshTokenService s =
              new RefreshTokenService(refreshTokenRepository, userRepository, tokenHasher);
          ReflectionTestUtils.setField(s, "diasExpiracao", 30L);
          return s;
        });
    ctx.refresh();
    service = ctx.getBean(RefreshTokenService.class);
    tm = ctx.getBean(RecordingTransactionManager.class);
  }

  @AfterEach
  void fecha() {
    ctx.close();
  }

  private static RefreshToken token(LocalDateTime revokedAt, LocalDateTime expiresAt) {
    return RefreshToken.builder()
        .id(1L)
        .tokenHash("hash(velho)")
        .userId(7L)
        .expiresAt(expiresAt)
        .revokedAt(revokedAt)
        .build();
  }

  @Test
  @DisplayName("Rotação válida: revoga o token antigo, emite um novo e comita")
  void rotacaoValida() {
    RefreshToken existente = token(null, BrazilTime.now().plusDays(1));
    User user = new User();
    when(refreshTokenRepository.findByTokenHashForUpdate("hash(velho)"))
        .thenReturn(Optional.of(existente));
    when(userRepository.findById(7L)).thenReturn(Optional.of(user));

    RefreshTokenService.RotationResult resultado = service.rotate("velho");

    assertThat(resultado.rawToken()).isEqualTo("novo-token");
    assertThat(resultado.user()).isSameAs(user);
    assertThat(existente.getRevokedAt()).isNotNull();
    assertThat(tm.events()).containsExactly("BEGIN", "COMMIT");
  }

  @Test
  @DisplayName("Token inexistente: TokenException (nada foi escrito, então comitar é inócuo)")
  void tokenInexistente() {
    when(refreshTokenRepository.findByTokenHashForUpdate(any())).thenReturn(Optional.empty());

    assertThatThrownBy(() -> service.rotate("x")).isInstanceOf(TokenException.class);

    assertThat(tm.events()).containsExactly("BEGIN", "COMMIT");
  }

  @Test
  @DisplayName("Token expirado: TokenException e nada é revogado")
  void tokenExpirado() {
    RefreshToken expirado = token(null, BrazilTime.now().minusMinutes(1));
    when(refreshTokenRepository.findByTokenHashForUpdate("hash(velho)"))
        .thenReturn(Optional.of(expirado));

    assertThatThrownBy(() -> service.rotate("velho")).isInstanceOf(TokenException.class);

    verify(refreshTokenRepository, never()).revokeAllActiveByUserId(anyLong(), any());
  }

  @Test
  @DisplayName(
      "AUD-001 CORRIGIDO: reuso fora da janela chama revokeAll e a transação COMITA (a revogação persiste)")
  void reusoForaDaJanelaRevogaTudoETransacaoComita() {
    // token já revogado (ex.: por rotação anterior ocorrida há muito tempo, sem registro em
    // memória)
    RefreshToken revogado = token(BrazilTime.now().minusHours(1), BrazilTime.now().plusDays(1));
    when(refreshTokenRepository.findByTokenHashForUpdate("hash(velho)"))
        .thenReturn(Optional.of(revogado));

    assertThatThrownBy(() -> service.rotate("velho")).isInstanceOf(TokenException.class);

    verify(refreshTokenRepository).revokeAllActiveByUserId(any(), any());
    // a exceção que recusa o pedido não desfaz mais o UPDATE em massa (noRollbackFor)
    assertThat(tm.events()).containsExactly("BEGIN", "COMMIT");
  }

  @Test
  @DisplayName(
      "Janela de tolerância (10 s): segunda chamada concorrente recebe o MESMO token novo, sem revogar tudo")
  void reusoDentroDaJanelaDevolveOMesmoTokenNovo() {
    RefreshToken existente = token(null, BrazilTime.now().plusDays(1));
    User user = new User();
    when(refreshTokenRepository.findByTokenHashForUpdate("hash(velho)"))
        .thenReturn(Optional.of(existente));
    when(userRepository.findById(7L)).thenReturn(Optional.of(user));

    RefreshTokenService.RotationResult primeira = service.rotate("velho");
    // o mesmo objeto agora está revogado (como no banco após o commit da 1ª chamada)
    RefreshTokenService.RotationResult segunda = service.rotate("velho");

    assertThat(segunda.rawToken()).isEqualTo(primeira.rawToken());
    verify(refreshTokenRepository, never()).revokeAllActiveByUserId(anyLong(), any());
    assertThat(tm.events()).containsExactly("BEGIN", "COMMIT", "BEGIN", "COMMIT");
  }
}
