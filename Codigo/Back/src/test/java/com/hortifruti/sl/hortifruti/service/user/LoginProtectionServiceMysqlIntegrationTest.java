package com.hortifruti.sl.hortifruti.service.user;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

import com.hortifruti.sl.hortifruti.exception.auth.AccountLockedException;
import com.hortifruti.sl.hortifruti.repository.user.LoginAuditLogRepository;
import com.hortifruti.sl.hortifruti.repository.user.LoginLockoutRepository;
import com.hortifruti.sl.hortifruti.service.notification.NotificationCoordinator;
import com.hortifruti.sl.hortifruti.service.notification.email.EmailTemplateService;
import jakarta.persistence.EntityManagerFactory;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.jdbc.DataSourceBuilder;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.dao.DataAccessException;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;

/**
 * Persistência e CONCORRÊNCIA de {@code LoginProtectionService} contra MySQL 8.4 REAL
 * (Testcontainers, dados fictícios, banco descartável), com proxy transacional como no Spring real.
 *
 * <p>Oráculo das corridas: o estado final do banco após N falhas CONCORRENTES precisa ser idêntico
 * ao de N falhas SEQUENCIAIS sobre outro identificador (nenhum incremento perdido, uma linha por
 * chave, sem exceção). Isso verifica o resultado persistido, não só a ausência de erro.
 */
@Testcontainers(disabledWithoutDocker = true)
class LoginProtectionServiceMysqlIntegrationTest {

  @Container static MySQLContainer mysql = new MySQLContainer("mysql:8.4");

  @Configuration
  @EnableTransactionManagement
  @EnableJpaRepositories(basePackageClasses = {LoginLockoutRepository.class})
  static class Config {
    @Bean
    DataSource dataSource() {
      return DataSourceBuilder.create()
          .url(mysql.getJdbcUrl())
          .username(mysql.getUsername())
          .password(mysql.getPassword())
          .build();
    }

    @Bean
    LocalContainerEntityManagerFactoryBean entityManagerFactory(DataSource ds) {
      LocalContainerEntityManagerFactoryBean f = new LocalContainerEntityManagerFactoryBean();
      f.setDataSource(ds);
      f.setPackagesToScan("com.hortifruti.sl.hortifruti.model");
      f.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
      f.setJpaPropertyMap(
          Map.of(
              "hibernate.hbm2ddl.auto",
              "create",
              "hibernate.physical_naming_strategy",
              "org.hibernate.boot.model.naming.CamelCaseToUnderscoresNamingStrategy",
              "hibernate.implicit_naming_strategy",
              "org.springframework.boot.hibernate.SpringImplicitNamingStrategy"));
      return f;
    }

    @Bean
    PlatformTransactionManager transactionManager(EntityManagerFactory emf) {
      return new JpaTransactionManager(emf);
    }

    @Bean
    JdbcTemplate jdbcTemplate(DataSource ds) {
      return new JdbcTemplate(ds);
    }

    @Bean
    LoginProtectionService loginProtectionService(
        LoginLockoutRepository l, LoginAuditLogRepository a) {
      LoginProtectionService s =
          new LoginProtectionService(
              l, a, mock(NotificationCoordinator.class), mock(EmailTemplateService.class));
      ReflectionTestUtils.setField(s, "maxAttempts", 3);
      ReflectionTestUtils.setField(s, "level1Minutes", 15L);
      ReflectionTestUtils.setField(s, "level2Minutes", 60L);
      ReflectionTestUtils.setField(s, "level3Minutes", 1440L);
      ReflectionTestUtils.setField(s, "resetAfterDays", 7L);
      ReflectionTestUtils.setField(s, "alertEmails", "");
      ReflectionTestUtils.setField(s, "alertThrottleMinutes", 30L);
      return s;
    }
  }

  static AnnotationConfigApplicationContext ctx;
  LoginProtectionService service;
  JdbcTemplate jdbc;

  @BeforeAll
  static void sobe() {
    ctx = new AnnotationConfigApplicationContext(Config.class);
  }

  @AfterAll
  static void desce() {
    ctx.close();
  }

  @BeforeEach
  void limpar() {
    service = ctx.getBean(LoginProtectionService.class);
    jdbc = ctx.getBean(JdbcTemplate.class);
    jdbc.update("delete from login_audit_logs");
    jdbc.update("delete from login_lockouts");
  }

  private record Estado(int tentativas, int nivel, boolean bloqueado) {}

  private Estado estado(String tipo, String id) {
    Map<String, Object> m =
        jdbc.queryForMap(
            "select failed_attempts, lockout_level, locked_until from login_lockouts"
                + " where identifier_type=? and identifier=?",
            tipo,
            id);
    return new Estado(
        ((Number) m.get("failed_attempts")).intValue(),
        ((Number) m.get("lockout_level")).intValue(),
        m.get("locked_until") != null);
  }

  private int linhas(String id) {
    return jdbc.queryForObject(
        "select count(*) from login_lockouts where identifier=?", Integer.class, id);
  }

  private int auditorias(String usuario) {
    return jdbc.queryForObject(
        "select count(*) from login_audit_logs where username=?", Integer.class, usuario);
  }

  /** Dispara {@code n} falhas simultâneas (largada sincronizada) e devolve as exceções. */
  private List<Throwable> falhasConcorrentes(int n, String usuario, String ip) throws Exception {
    ExecutorService pool = Executors.newFixedThreadPool(n);
    CyclicBarrier largada = new CyclicBarrier(n);
    List<Future<Throwable>> fs = new ArrayList<>();
    for (int i = 0; i < n; i++) {
      fs.add(
          pool.submit(
              () -> {
                try {
                  largada.await(20, TimeUnit.SECONDS);
                  service.registerFailure(usuario, ip, "UA", true);
                  return null;
                } catch (Throwable t) {
                  return t;
                }
              }));
    }
    List<Throwable> erros = new ArrayList<>();
    for (Future<Throwable> f : fs) {
      Throwable t = f.get(120, TimeUnit.SECONDS);
      if (t != null) {
        erros.add(t);
      }
    }
    pool.shutdownNow();
    return erros;
  }

  private void falhasSequenciais(int n, String usuario, String ip) {
    for (int i = 0; i < n; i++) {
      service.registerFailure(usuario, ip, "UA", true);
    }
  }

  @Test
  void duasRequisicoesSimultaneasParaIdentificadorNovoSemErroELinhaUnica() throws Exception {
    List<Throwable> erros = falhasConcorrentes(2, "dois", "10.1.0.1");

    assertThat(erros).isEmpty();
    assertThat(linhas("dois")).isEqualTo(1);
    assertThat(linhas("10.1.0.1")).isEqualTo(1);
    assertThat(estado("ACCOUNT", "dois")).isEqualTo(new Estado(2, 0, false));
    assertThat(auditorias("dois")).isEqualTo(2);
  }

  @Test
  void dezRequisicoesSimultaneasEquivalemAExecucaoSequencialSemPerdaDeIncremento()
      throws Exception {
    List<Throwable> erros = falhasConcorrentes(10, "dez", "10.1.0.2");
    falhasSequenciais(10, "seq", "10.1.1.2");

    assertThat(erros)
        .as("nenhuma thread pode falhar (nem AssertionFailure nem rollback)")
        .isEmpty();
    assertThat(linhas("dez")).isEqualTo(1);
    assertThat(linhas("10.1.0.2")).isEqualTo(1);
    // 10 falhas: bloqueia na 3ª (nível 1, zera), as 7 seguintes contam sobre o bloqueio vigente.
    assertThat(estado("ACCOUNT", "seq")).isEqualTo(new Estado(7, 1, true));
    assertThat(estado("ACCOUNT", "dez")).isEqualTo(estado("ACCOUNT", "seq"));
    assertThat(estado("IP", "10.1.0.2")).isEqualTo(estado("IP", "10.1.1.2"));
    assertThat(auditorias("dez")).isEqualTo(10);
  }

  @Test
  void incrementosConcorrentesSobreIdentificadorExistenteNaoSePerdem() throws Exception {
    service.registerFailure("existe", "10.1.0.3", "UA", true);
    service.registerFailure("existe-seq", "10.1.1.3", "UA", true);

    List<Throwable> erros = falhasConcorrentes(10, "existe", "10.1.0.3");
    falhasSequenciais(10, "existe-seq", "10.1.1.3");

    assertThat(erros).isEmpty();
    assertThat(linhas("existe")).isEqualTo(1);
    assertThat(estado("ACCOUNT", "existe")).isEqualTo(estado("ACCOUNT", "existe-seq"));
    assertThat(estado("IP", "10.1.0.3")).isEqualTo(estado("IP", "10.1.1.3"));
    assertThat(auditorias("existe")).isEqualTo(11);
  }

  @Test
  void contadorSemBloqueioConcorrenteSomaExatamente() throws Exception {
    // 2 falhas concorrentes abaixo do limite (3): o contador persistido tem de ser exatamente 2.
    assertThat(falhasConcorrentes(2, "soma", "10.1.0.4")).isEmpty();
    assertThat(estado("ACCOUNT", "soma").tentativas()).isEqualTo(2);
  }

  @Test
  void bloqueioProgressivoERecuperacaoPersistidos() {
    for (int i = 0; i < 3; i++) {
      service.registerFailure("prog", "10.1.0.5", "UA", true);
    }
    assertThat(estado("ACCOUNT", "prog")).isEqualTo(new Estado(0, 1, true));
    assertThatThrownBy(() -> service.assertNotLocked("prog", "10.9.9.9", "UA"))
        .isInstanceOf(AccountLockedException.class);
    assertThat(
            jdbc.queryForObject(
                "select failure_reason from login_audit_logs order by id desc limit 1",
                String.class))
        .isEqualTo("ACCOUNT_LOCKED");

    jdbc.update(
        "update login_lockouts set locked_until = ?",
        java.time.LocalDateTime.now().minusMinutes(1));
    for (int i = 0; i < 3; i++) {
      service.registerFailure("prog", "10.1.0.5", "UA", true);
    }
    assertThat(estado("ACCOUNT", "prog").nivel()).isEqualTo(2);

    jdbc.update("update login_lockouts set locked_until = null");
    service.registerSuccess("prog", "10.1.0.5", "UA");
    assertThat(estado("ACCOUNT", "prog")).isEqualTo(new Estado(0, 0, false));
    assertThat(estado("IP", "10.1.0.5")).isEqualTo(new Estado(0, 0, false));
    service.assertNotLocked("prog", "10.1.0.5", "UA");
  }

  @Test
  void bloqueioSobreviveANovaInstanciaPoisEstaNoBanco() {
    falhasSequenciais(3, "persiste", "10.1.0.6");

    LoginProtectionService outra = ctx.getBean(LoginProtectionService.class);
    assertThatThrownBy(() -> outra.assertNotLocked("persiste", "10.9.9.9", "UA"))
        .isInstanceOf(AccountLockedException.class);
  }

  @Test
  void falhaRealDePersistenciaEPropagadaEFazRollbackCompleto() {
    String enorme = "x".repeat(300); // identifier é varchar(255): violação REAL do banco

    assertThatThrownBy(() -> service.registerFailure(enorme, "10.1.0.7", "UA", true))
        .isInstanceOf(DataAccessException.class);

    // rollback completo: nem contador de IP nem auditoria ficaram para trás
    assertThat(linhas("10.1.0.7")).isZero();
    assertThat(jdbc.queryForObject("select count(*) from login_audit_logs", Integer.class))
        .isZero();
    // e o serviço segue utilizável depois da falha
    service.registerFailure("depois", "10.1.0.7", "UA", true);
    assertThat(estado("ACCOUNT", "depois").tentativas()).isEqualTo(1);
  }
}
