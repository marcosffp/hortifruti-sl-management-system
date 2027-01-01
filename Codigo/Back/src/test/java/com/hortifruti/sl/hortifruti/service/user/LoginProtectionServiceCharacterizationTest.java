package com.hortifruti.sl.hortifruti.service.user;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.hortifruti.sl.hortifruti.exception.auth.AccountLockedException;
import com.hortifruti.sl.hortifruti.model.user.LoginAuditLog;
import com.hortifruti.sl.hortifruti.model.user.LoginAuditLog.FailureReason;
import com.hortifruti.sl.hortifruti.model.user.LoginLockout;
import com.hortifruti.sl.hortifruti.model.user.LoginLockout.IdentifierType;
import com.hortifruti.sl.hortifruti.repository.user.LoginAuditLogRepository;
import com.hortifruti.sl.hortifruti.repository.user.LoginLockoutRepository;
import com.hortifruti.sl.hortifruti.service.notification.NotificationCoordinator;
import com.hortifruti.sl.hortifruti.service.notification.email.EmailTemplateService;
import com.hortifruti.sl.hortifruti.util.BrazilTime;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * Caracterização (Etapa 2.5) do comportamento de {@code LoginProtectionService} ANTES e DEPOIS da
 * mudança de pacote: contadores por conta e por IP, lockout progressivo, reset, alerta com
 * throttle, auditoria e corrida na criação do contador. Os repositórios são substituídos por um
 * armazenamento em memória com a mesma chave natural (tipo + identificador) do banco.
 */
class LoginProtectionServiceCharacterizationTest {

  private final Map<String, LoginLockout> banco = new HashMap<>();
  private final List<LoginAuditLog> auditoria = new ArrayList<>();

  private LoginLockoutRepository lockouts;
  private LoginAuditLogRepository audits;
  private NotificationCoordinator notificacao;
  private EmailTemplateService templates;
  private LoginProtectionService service;

  private static String chave(IdentifierType t, String id) {
    return t + "|" + id;
  }

  @BeforeEach
  void preparar() {
    lockouts = mock(LoginLockoutRepository.class);
    audits = mock(LoginAuditLogRepository.class);
    notificacao = mock(NotificationCoordinator.class);
    templates = mock(EmailTemplateService.class);

    when(lockouts.findByIdentifierTypeAndIdentifier(any(), anyString()))
        .thenAnswer(i -> Optional.ofNullable(banco.get(chave(i.getArgument(0), i.getArgument(1)))));
    when(lockouts.insertIfAbsent(anyString(), anyString(), any()))
        .thenAnswer(
            i -> {
              IdentifierType t = IdentifierType.valueOf(i.getArgument(0));
              String id = i.getArgument(1);
              if (banco.containsKey(chave(t, id))) {
                return 0;
              }
              banco.put(
                  chave(t, id), LoginLockout.builder().identifierType(t).identifier(id).build());
              return 1;
            });
    when(lockouts.findForUpdate(any(), anyString()))
        .thenAnswer(i -> Optional.ofNullable(banco.get(chave(i.getArgument(0), i.getArgument(1)))));
    when(lockouts.save(any(LoginLockout.class)))
        .thenAnswer(
            i -> {
              LoginLockout l = i.getArgument(0);
              banco.put(chave(l.getIdentifierType(), l.getIdentifier()), l);
              return l;
            });
    when(audits.save(any(LoginAuditLog.class)))
        .thenAnswer(
            i -> {
              auditoria.add(i.getArgument(0));
              return i.getArgument(0);
            });
    when(templates.processTemplate(eq("login-lockout-alert"), any())).thenReturn("<corpo>");

    service = new LoginProtectionService(lockouts, audits, notificacao, templates);
    ReflectionTestUtils.setField(service, "maxAttempts", 3);
    ReflectionTestUtils.setField(service, "level1Minutes", 15L);
    ReflectionTestUtils.setField(service, "level2Minutes", 60L);
    ReflectionTestUtils.setField(service, "level3Minutes", 1440L);
    ReflectionTestUtils.setField(service, "resetAfterDays", 7L);
    ReflectionTestUtils.setField(service, "alertEmails", "");
    ReflectionTestUtils.setField(service, "alertThrottleMinutes", 30L);
  }

  private void falhar(int vezes, String user, String ip) {
    for (int i = 0; i < vezes; i++) {
      service.registerFailure(user, ip, "UA", true);
    }
  }

  private LoginLockout conta(String user) {
    return banco.get(chave(IdentifierType.ACCOUNT, user));
  }

  private LoginLockout ip(String ip) {
    return banco.get(chave(IdentifierType.IP, ip));
  }

  @Test
  void semBloqueioNaoLancaNemAudita() {
    service.assertNotLocked("ana", "1.1.1.1", "UA");
    assertThat(auditoria).isEmpty();
  }

  @Test
  void falhasAbaixoDoLimiteApenasContam() {
    falhar(2, "ana", "1.1.1.1");

    assertThat(conta("ana").getFailedAttempts()).isEqualTo(2);
    assertThat(conta("ana").getLockedUntil()).isNull();
    assertThat(ip("1.1.1.1").getFailedAttempts()).isEqualTo(2);
    assertThat(auditoria).hasSize(2);
    assertThat(auditoria).allMatch(a -> !a.isSuccess());
    assertThat(auditoria).allMatch(a -> a.getFailureReason() == FailureReason.BAD_PASSWORD);
    service.assertNotLocked("ana", "1.1.1.1", "UA");
  }

  @Test
  void terceiraFalhaBloqueiaContaEIpNoNivel1PorQuinzeMinutosEZeraContador() {
    LocalDateTime antes = BrazilTime.now();
    falhar(3, "ana", "1.1.1.1");
    LocalDateTime depois = BrazilTime.now();

    LoginLockout c = conta("ana");
    assertThat(c.getLockoutLevel()).isEqualTo(1);
    assertThat(c.getFailedAttempts()).isZero();
    assertThat(c.getLockedUntil())
        .isBetween(antes.plusMinutes(15).minusSeconds(1), depois.plusMinutes(15).plusSeconds(1));
    assertThat(ip("1.1.1.1").getLockoutLevel()).isEqualTo(1);
  }

  @Test
  void contaBloqueadaLancaExcecaoGenericaComRetryAfterEAuditaAccountLocked() {
    falhar(3, "ana", "1.1.1.1");
    auditoria.clear();

    assertThatThrownBy(() -> service.assertNotLocked("ana", "9.9.9.9", "UA"))
        .isInstanceOfSatisfying(
            AccountLockedException.class,
            e -> {
              assertThat(e.getMessage())
                  .isEqualTo(
                      "Credenciais inválidas ou acesso temporariamente restrito. Tente novamente"
                          + " mais tarde.");
              assertThat(e.getRetryAfterSeconds()).isBetween(14L * 60, 15L * 60);
            });
    assertThat(auditoria).hasSize(1);
    assertThat(auditoria.get(0).getFailureReason()).isEqualTo(FailureReason.ACCOUNT_LOCKED);
    assertThat(auditoria.get(0).isSuccess()).isFalse();
  }

  @Test
  void ipBloqueadoBloqueiaOutraContaEAuditaIpLocked() {
    falhar(3, "ana", "1.1.1.1");
    auditoria.clear();

    assertThatThrownBy(() -> service.assertNotLocked("outra-conta", "1.1.1.1", "UA"))
        .isInstanceOf(AccountLockedException.class);
    assertThat(auditoria.get(0).getFailureReason()).isEqualTo(FailureReason.IP_LOCKED);
  }

  @Test
  void usuarioInexistenteContaSoOIpEAuditaUserNotFound() {
    service.registerFailure("fantasma", "2.2.2.2", "UA", false);

    assertThat(conta("fantasma")).isNull();
    assertThat(ip("2.2.2.2").getFailedAttempts()).isEqualTo(1);
    assertThat(auditoria.get(0).getFailureReason()).isEqualTo(FailureReason.USER_NOT_FOUND);
  }

  @Test
  void nivelDeBloqueioProgrideAte3ECapaNoNivel3() {
    LoginLockout c;
    falhar(3, "ana", "1.1.1.1");
    c = conta("ana");
    assertThat(c.getLockoutLevel()).isEqualTo(1);

    // lockout expirou: nova rodada de falhas sobe de nível
    c.setLockedUntil(BrazilTime.now().minusMinutes(1));
    falhar(3, "ana", "1.1.1.1");
    assertThat(c.getLockoutLevel()).isEqualTo(2);
    assertThat(c.getLockedUntil()).isAfter(BrazilTime.now().plusMinutes(59));

    c.setLockedUntil(BrazilTime.now().minusMinutes(1));
    falhar(3, "ana", "1.1.1.1");
    assertThat(c.getLockoutLevel()).isEqualTo(3);
    assertThat(c.getLockedUntil()).isAfter(BrazilTime.now().plusMinutes(1439));

    c.setLockedUntil(BrazilTime.now().minusMinutes(1));
    falhar(3, "ana", "1.1.1.1");
    assertThat(c.getLockoutLevel()).isEqualTo(3);
  }

  @Test
  void sucessoZeraContadoresDeContaEIpEAuditaSucesso() {
    falhar(2, "ana", "1.1.1.1");
    auditoria.clear();

    service.registerSuccess("ana", "1.1.1.1", "UA");

    assertThat(conta("ana").getFailedAttempts()).isZero();
    assertThat(conta("ana").getLockoutLevel()).isZero();
    assertThat(conta("ana").getLockedUntil()).isNull();
    assertThat(ip("1.1.1.1").getFailedAttempts()).isZero();
    assertThat(auditoria).hasSize(1);
    assertThat(auditoria.get(0).isSuccess()).isTrue();
    assertThat(auditoria.get(0).getFailureReason()).isNull();
  }

  @Test
  void sucessoSemContadoresPrevioNaoCriaLinhas() {
    service.registerSuccess("nova", "3.3.3.3", "UA");
    assertThat(banco).isEmpty();
    assertThat(auditoria).hasSize(1);
  }

  @Test
  void falhasAntigasSemLockoutAtivoSaoZeradasAposOPeriodoLimpo() {
    falhar(2, "ana", "1.1.1.1");
    LoginLockout c = conta("ana");
    c.setLastAttemptAt(BrazilTime.now().minusDays(8));
    c.setLockoutLevel(2);

    service.registerFailure("ana", "1.1.1.1", "UA", true);

    assertThat(c.getFailedAttempts()).isEqualTo(1);
    assertThat(c.getLockoutLevel()).isZero();
  }

  @Test
  void falhaRealDePersistenciaEhPropagadaESemAuditoriaParcial() {
    doThrow(new org.springframework.dao.DataAccessResourceFailureException("banco fora"))
        .when(lockouts)
        .insertIfAbsent(anyString(), anyString(), any());

    assertThatThrownBy(() -> service.registerFailure("ana", "1.1.1.1", "UA", true))
        .isInstanceOf(org.springframework.dao.DataAccessResourceFailureException.class);
    assertThat(auditoria).isEmpty();
  }

  @Test
  void criacaoDoContadorNaoUsaMaisCapturaDeExcecaoDeUnicidade() {
    falhar(1, "ana", "1.1.1.1");

    verify(lockouts, times(2)).insertIfAbsent(anyString(), anyString(), any());
    verify(lockouts, times(2)).findForUpdate(any(), anyString());
  }

  @Test
  void semEmailsConfiguradosNaoEnviaAlerta() {
    falhar(3, "ana", "1.1.1.1");
    verify(notificacao, never()).sendEmailOnly(anyString(), anyString(), anyString(), any(), any());
  }

  @Test
  void bloqueioEnviaAlertaParaCadaDestinatarioComVariaveisDoTemplate() {
    ReflectionTestUtils.setField(service, "alertEmails", " a@x.com , b@x.com ,, ");

    falhar(3, "ana", "1.1.1.1");

    ArgumentCaptor<Map<String, String>> vars = ArgumentCaptor.forClass(Map.class);
    verify(templates, times(2)).processTemplate(eq("login-lockout-alert"), vars.capture());
    Map<String, String> v = vars.getAllValues().get(0);
    assertThat(v)
        .containsEntry("IDENTIFIER_TYPE", "Conta")
        .containsEntry("IDENTIFIER", "ana")
        .containsEntry("USERNAME", "ana")
        .containsEntry("IP", "1.1.1.1")
        .containsEntry("USER_AGENT", "UA")
        .containsEntry("ATTEMPT_COUNT", "3")
        .containsEntry("LOCKOUT_LEVEL", "1")
        .containsEntry("LOCKOUT_DURATION", "15 minutos")
        .containsKey("TIMESTAMP");
    assertThat(vars.getAllValues().get(1)).containsEntry("IDENTIFIER_TYPE", "Endereço IP");
    String assunto = "Alerta de segurança: bloqueio de login ativado";
    verify(notificacao, times(2)).sendEmailOnly("a@x.com", assunto, "<corpo>", null, null);
    verify(notificacao, times(2)).sendEmailOnly("b@x.com", assunto, "<corpo>", null, null);
    verify(notificacao, never()).sendEmailOnly(eq(""), anyString(), anyString(), any(), any());
  }

  @Test
  void alertaTemThrottlePorLockout() {
    ReflectionTestUtils.setField(service, "alertEmails", "a@x.com");
    falhar(3, "ana", "1.1.1.1");
    verify(notificacao, times(2))
        .sendEmailOnly(eq("a@x.com"), anyString(), anyString(), any(), any());

    LoginLockout c = conta("ana");
    // novo lockout dentro da janela de throttle (30 min) NÃO reenvia
    c.setLockedUntil(BrazilTime.now().minusMinutes(1));
    falhar(3, "ana", "1.1.1.1");
    verify(notificacao, times(2))
        .sendEmailOnly(eq("a@x.com"), anyString(), anyString(), any(), any());

    // fora da janela: reenvia para a conta
    c.setLockedUntil(BrazilTime.now().minusMinutes(1));
    c.setLastEmailSentAt(BrazilTime.now().minusMinutes(31));
    falhar(3, "ana", "1.1.1.1");
    verify(notificacao, times(3))
        .sendEmailOnly(eq("a@x.com"), anyString(), anyString(), any(), any());
  }

  @Test
  void falhaNoEnvioDoEmailNaoQuebraORegistroDaFalha() {
    ReflectionTestUtils.setField(service, "alertEmails", "a@x.com,b@x.com");
    doThrow(new RuntimeException("smtp fora"))
        .when(notificacao)
        .sendEmailOnly(eq("a@x.com"), anyString(), anyString(), isNull(), isNull());

    falhar(3, "ana", "1.1.1.1");

    assertThat(conta("ana").getLockoutLevel()).isEqualTo(1);
    verify(notificacao, times(2))
        .sendEmailOnly(eq("b@x.com"), anyString(), anyString(), any(), any());
  }

  @Test
  void duracaoDoAlertaEhFormatadaEmDiasEHoras() {
    ReflectionTestUtils.setField(service, "alertEmails", "a@x.com");
    ReflectionTestUtils.setField(service, "level1Minutes", 60L);
    falhar(3, "ana", "1.1.1.1");
    ArgumentCaptor<Map<String, String>> vars = ArgumentCaptor.forClass(Map.class);
    verify(templates, times(2)).processTemplate(eq("login-lockout-alert"), vars.capture());
    assertThat(vars.getAllValues().get(0)).containsEntry("LOCKOUT_DURATION", "1 hora");
  }
}
