package com.hortifruti.sl.hortifruti.service.operation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.hortifruti.sl.hortifruti.TestUsers;
import com.hortifruti.sl.hortifruti.dto.operation.OperationStatusResponse;
import com.hortifruti.sl.hortifruti.exception.operation.OperationException;
import com.hortifruti.sl.hortifruti.model.AuthenticatedUser;
import com.hortifruti.sl.hortifruti.model.operation.IdempotentOperationType;
import com.hortifruti.sl.hortifruti.model.operation.OperationItemStatus;
import com.hortifruti.sl.hortifruti.model.operation.OperationState;
import com.hortifruti.sl.hortifruti.repository.operation.IdempotentOperationItemRepository;
import com.hortifruti.sl.hortifruti.repository.operation.IdempotentOperationRepository;
import com.hortifruti.sl.hortifruti.service.operation.IdempotentOperationService.Claim;
import com.hortifruti.sl.hortifruti.service.operation.IdempotentOperationService.ClaimOutcome;
import com.hortifruti.sl.hortifruti.support.BancoMysql;
import jakarta.persistence.EntityManagerFactory;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.jdbc.DataSourceBuilder;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.DependsOn;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.springframework.test.util.AopTestUtils;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.testcontainers.junit.jupiter.Testcontainers;
import tools.jackson.databind.ObjectMapper;

/**
 * Idempotência de operações contra MySQL 9.7 REAL (nenhum provedor externo é chamado: aqui só o
 * registro/estado). O esquema vem da migration V38/V39 aplicada pelo FLYWAY num banco já existente
 * (baseline), como em hml/prod — e o Hibernate roda em {@code validate}, então um descompasso entre
 * a migration e as entidades derruba o contexto.
 */
@Testcontainers(disabledWithoutDocker = true)
class IdempotentOperationMysqlIntegrationTest {

  static final BancoMysql mysql = BancoMysql.novo();

  @Configuration
  @EnableTransactionManagement
  @EnableJpaRepositories(basePackageClasses = IdempotentOperationRepository.class)
  static class Config {
    @Bean
    DataSource dataSource() {
      return DataSourceBuilder.create()
          .url(mysql.getJdbcUrl())
          .username(mysql.getUsername())
          .password(mysql.getPassword())
          .build();
    }

    /** Banco "existente" (não vazio) + baseline 37 + migrate: aplica exatamente V38 e V39. */
    @Bean
    Flyway flyway(DataSource ds) {
      new JdbcTemplate(ds).execute("CREATE TABLE IF NOT EXISTS legado (id BIGINT PRIMARY KEY)");
      Flyway flyway =
          Flyway.configure()
              .dataSource(ds)
              .locations("classpath:db/migration")
              .baselineOnMigrate(true)
              .baselineVersion("37")
              .load();
      flyway.migrate();
      return flyway;
    }

    @Bean
    @DependsOn("flyway")
    LocalContainerEntityManagerFactoryBean entityManagerFactory(DataSource ds) {
      LocalContainerEntityManagerFactoryBean f = new LocalContainerEntityManagerFactoryBean();
      f.setDataSource(ds);
      f.setPackagesToScan("com.hortifruti.sl.hortifruti.model.operation");
      f.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
      f.setJpaPropertyMap(
          Map.of(
              "hibernate.hbm2ddl.auto",
              "validate",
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
    IdempotentOperationService idempotentOperationService(
        IdempotentOperationRepository operations, IdempotentOperationItemRepository items) {
      return new IdempotentOperationService(
          operations, items, new ObjectMapper(), Duration.ofMinutes(15));
    }
  }

  static AnnotationConfigApplicationContext ctx;
  IdempotentOperationService service;
  IdempotentOperationService target;
  JdbcTemplate jdbc;

  final AuthenticatedUser manager = TestUsers.manager();
  final AuthenticatedUser employee = TestUsers.employee();
  final AuthenticatedUser other = TestUsers.otherEmployee();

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
    service = ctx.getBean(IdempotentOperationService.class);
    target = AopTestUtils.getUltimateTargetObject(service);
    ReflectionTestUtils.setField(target, "processingTimeout", Duration.ofMinutes(15));
    jdbc = ctx.getBean(JdbcTemplate.class);
    jdbc.update("delete from idempotent_operation"); // cascata nos itens
  }

  private static String newKey() {
    return UUID.randomUUID().toString();
  }

  private Claim claim(String key, AuthenticatedUser user, String ref, String hash) {
    return service.claim(key, IdempotentOperationType.NOTIFICATION_CLIENT, user, ref, hash);
  }

  private String statusOf(String key, String ref) {
    return jdbc.queryForObject(
        "select i.status from idempotent_operation_item i join idempotent_operation o on"
            + " o.id = i.operation_id where o.operation_key = ? and i.recipient_ref = ?",
        String.class,
        key,
        ref);
  }

  // ---- migration ----------------------------------------------------------------------------

  @Test
  @DisplayName("MIGRATION: Flyway aplicou V38 e V39 sobre o baseline 37 e o Hibernate validou")
  void migrationAplicadaEEntidadesValidadas() {
    List<String> versions =
        jdbc.queryForList(
            "select version from flyway_schema_history where version is not null order by"
                + " installed_rank",
            String.class);
    assertThat(versions).contains("37", "38", "39");
    assertThat(
            jdbc.queryForObject(
                "select count(*) from information_schema.tables where table_schema = database()"
                    + " and table_name in ('idempotent_operation', 'idempotent_operation_item')",
                Integer.class))
        .isEqualTo(2);
  }

  @Test
  @DisplayName("MIGRATION: reaplicar é no-op (Flyway não reexecuta) e não perde dados")
  void reaplicarNaoPerdeDados() {
    String key = newKey();
    claim(key, employee, "client:1", "h1");

    Flyway.configure()
        .dataSource(ctx.getBean(DataSource.class))
        .locations("classpath:db/migration")
        .baselineOnMigrate(true)
        .load()
        .migrate();

    assertThat(statusOf(key, "client:1")).isEqualTo("PROCESSING");
  }

  @Test
  @DisplayName("MIGRATION: a unicidade da chave e do (operação, destinatário) é do BANCO")
  void restricoesDeUnicidadeExistemNoBanco() {
    String key = newKey();
    claim(key, employee, "client:1", "h1");

    assertThatThrownBy(
            () ->
                jdbc.update(
                    "insert into idempotent_operation (operation_key, operation_type, owner_user_id,"
                        + " owner_username, created_at, updated_at) values (?, 'NOTIFICATION_CLIENT',"
                        + " 2, 'x', now(), now())",
                    key))
        .hasMessageContaining("Duplicate");
    assertThatThrownBy(
            () ->
                jdbc.update(
                    "insert into idempotent_operation_item (operation_id, recipient_ref, status,"
                        + " created_at, updated_at) select id, 'client:1', 'PENDING', now(), now()"
                        + " from idempotent_operation where operation_key = ?",
                    key))
        .hasMessageContaining("Duplicate");
  }

  // ---- idempotência -------------------------------------------------------------------------

  @Test
  @DisplayName("primeira chamada executa; repetição enquanto processa NÃO executa de novo")
  void repeticaoEnquantoProcessaNaoExecuta() {
    String key = newKey();

    assertThat(claim(key, employee, "client:1", "h").outcome()).isEqualTo(ClaimOutcome.EXECUTE);
    assertThat(claim(key, employee, "client:1", "h").outcome()).isEqualTo(ClaimOutcome.IN_PROGRESS);
  }

  @Test
  @DisplayName("repetição depois do sucesso devolve o resultado registrado, sem executar")
  void repeticaoAposSucessoDevolveResultado() {
    String key = newKey();
    Claim first = claim(key, employee, "client:1", "h");
    service.succeed(first.itemId(), "Enviado com sucesso", "{\"emailStatus\":\"OK\"}");

    Claim again = claim(key, employee, "client:1", "h");

    assertThat(again.outcome()).isEqualTo(ClaimOutcome.REPLAY);
    assertThat(again.status()).isEqualTo(OperationItemStatus.SUCCEEDED);
    assertThat(again.message()).isEqualTo("Enviado com sucesso");
    assertThat(again.detailJson()).contains("emailStatus");
  }

  @Test
  @DisplayName("repetição depois de FALHA CONFIRMADA devolve a falha (nova tentativa = nova chave)")
  void repeticaoAposFalhaDevolveFalha() {
    String key = newKey();
    Claim first = claim(key, employee, "client:1", "h");
    service.fail(first.itemId(), "Cliente sem e-mail", null);

    Claim again = claim(key, employee, "client:1", "h");

    assertThat(again.outcome()).isEqualTo(ClaimOutcome.REPLAY);
    assertThat(again.status()).isEqualTo(OperationItemStatus.FAILED);
  }

  @Test
  @DisplayName("repetição depois de RESULTADO INCERTO continua incerta e NUNCA executa")
  void repeticaoAposIncertoNuncaExecuta() {
    String key = newKey();
    Claim first = claim(key, employee, "client:1", "h");
    service.unknown(first.itemId(), "timeout", null);

    for (int i = 0; i < 5; i++) {
      Claim again = claim(key, employee, "client:1", "h");
      assertThat(again.outcome()).isEqualTo(ClaimOutcome.REPLAY);
      assertThat(again.status()).isEqualTo(OperationItemStatus.UNKNOWN);
    }
    assertThat(statusOf(key, "client:1")).isEqualTo("UNKNOWN");
  }

  @Test
  @DisplayName("mesma chave + conteúdo DIFERENTE é recusada, não aceita como a original")
  void mesmaChaveComPayloadDiferenteERecusada() {
    String key = newKey();
    claim(key, employee, "client:1", "conteudo-A");

    assertThatThrownBy(() -> claim(key, employee, "client:1", "conteudo-B"))
        .isInstanceOfSatisfying(
            OperationException.class,
            e -> assertThat(e.getCode()).isEqualTo("IDEMPOTENCY_KEY_REUSED"));
  }

  @Test
  @DisplayName("chaves diferentes são operações independentes (ambas executam)")
  void chavesDiferentesExecutamAmbas() {
    assertThat(claim(newKey(), employee, "client:1", "h").outcome())
        .isEqualTo(ClaimOutcome.EXECUTE);
    assertThat(claim(newKey(), employee, "client:1", "h").outcome())
        .isEqualTo(ClaimOutcome.EXECUTE);
  }

  @Test
  @DisplayName("destinatários diferentes da mesma operação são itens independentes")
  void destinatariosDiferentesSaoIndependentes() {
    String key = newKey();

    assertThat(claim(key, employee, "client:1", "h1").outcome()).isEqualTo(ClaimOutcome.EXECUTE);
    assertThat(claim(key, employee, "client:2", "h2").outcome()).isEqualTo(ClaimOutcome.EXECUTE);
    assertThat(claim(key, employee, "client:1", "h1").outcome())
        .isEqualTo(ClaimOutcome.IN_PROGRESS);
  }

  @Test
  @DisplayName("chave de outro usuário ou de outro tipo: conflito (não reconhece nem executa)")
  void chaveDeOutroUsuarioOuTipoEConflito() {
    String key = newKey();
    claim(key, employee, "client:1", "h");

    assertThatThrownBy(() -> claim(key, other, "client:1", "h"))
        .isInstanceOfSatisfying(
            OperationException.class,
            e -> assertThat(e.getCode()).isEqualTo("IDEMPOTENCY_KEY_CONFLICT"));
    assertThatThrownBy(
            () ->
                service.claim(
                    key, IdempotentOperationType.STATEMENT_IMPORT, employee, "client:1", "h"))
        .isInstanceOfSatisfying(
            OperationException.class,
            e -> assertThat(e.getCode()).isEqualTo("IDEMPOTENCY_KEY_CONFLICT"));
  }

  @Test
  @DisplayName("chave malformada é recusada (400) antes de tocar no banco")
  void chaveInvalida() {
    for (String bad :
        new String[] {null, "", "curta", "x".repeat(65), "tem espaço no meio 1234567"}) {
      assertThatThrownBy(() -> claim(bad, employee, "client:1", "h"))
          .isInstanceOfSatisfying(
              OperationException.class,
              e -> assertThat(e.getCode()).isEqualTo("INVALID_IDEMPOTENCY_KEY"));
    }
    assertThat(jdbc.queryForObject("select count(*) from idempotent_operation", Integer.class))
        .isZero();
  }

  // ---- concorrência -------------------------------------------------------------------------

  private <T> List<T> concurrently(int threads, java.util.function.IntFunction<T> work)
      throws Exception {
    ExecutorService pool = Executors.newFixedThreadPool(threads);
    CountDownLatch start = new CountDownLatch(1);
    List<Future<T>> futures = new ArrayList<>();
    for (int i = 0; i < threads; i++) {
      int n = i;
      futures.add(
          pool.submit(
              (Callable<T>)
                  () -> {
                    start.await();
                    return work.apply(n);
                  }));
    }
    start.countDown();
    List<T> out = new ArrayList<>();
    for (Future<T> f : futures) {
      out.add(f.get(60, TimeUnit.SECONDS));
    }
    pool.shutdown();
    return out;
  }

  @Test
  @DisplayName(
      "CONCORRÊNCIA: 32 requisições simultâneas, mesma chave e destinatário -> UMA executa")
  void trintaEDuasSimultaneasUmaExecuta() throws Exception {
    String key = newKey();

    List<ClaimOutcome> outcomes =
        concurrently(32, n -> claim(key, employee, "client:1", "h").outcome());

    assertThat(outcomes.stream().filter(o -> o == ClaimOutcome.EXECUTE)).hasSize(1);
    assertThat(outcomes.stream().filter(o -> o == ClaimOutcome.IN_PROGRESS)).hasSize(31);
    assertThat(jdbc.queryForObject("select count(*) from idempotent_operation", Integer.class))
        .isEqualTo(1);
    assertThat(jdbc.queryForObject("select count(*) from idempotent_operation_item", Integer.class))
        .isEqualTo(1);
  }

  @Test
  @DisplayName("CONCORRÊNCIA: 16 chaves × 6 repetições cada -> exatamente 16 execuções")
  void variasChavesComRepeticoesSimultaneas() throws Exception {
    List<String> keys = new ArrayList<>();
    for (int i = 0; i < 16; i++) {
      keys.add(newKey());
    }

    List<ClaimOutcome> outcomes =
        concurrently(16 * 6, n -> claim(keys.get(n % 16), employee, "client:1", "h").outcome());

    assertThat(outcomes.stream().filter(o -> o == ClaimOutcome.EXECUTE)).hasSize(16);
  }

  @Test
  @DisplayName("CONCORRÊNCIA: consultas simultâneas durante o envio não alteram nada")
  void consultasSimultaneasNaoAlteram() throws Exception {
    String key = newKey();
    claim(key, employee, "client:1", "h");

    List<OperationState> states = concurrently(20, n -> service.status(key, employee).state());

    assertThat(states).allMatch(s -> s == OperationState.PROCESSING);
    assertThat(statusOf(key, "client:1")).isEqualTo("PROCESSING");
  }

  @Test
  @DisplayName("CONCORRÊNCIA: sucesso e recuperação disputando o mesmo item terminam consistentes")
  void conclusaoNaoSobrescreveResultadoJaDefinido() {
    String key = newKey();
    Claim c = claim(key, employee, "client:1", "h");

    assertThat(service.succeed(c.itemId(), "ok", null)).isTrue();
    // uma segunda conclusão (ex.: reprocessamento atrasado) não pode regravar nem regredir
    assertThat(service.fail(c.itemId(), "tarde", null)).isFalse();
    assertThat(service.unknown(c.itemId(), "tarde", null)).isFalse();
    assertThat(statusOf(key, "client:1")).isEqualTo("SUCCEEDED");
  }

  // ---- registro, status e permissões --------------------------------------------------------

  @Test
  @DisplayName("registro do lote: cada destinatário nasce PENDING; repetir é idempotente")
  void registroDoLote() {
    String key = newKey();
    OperationStatusResponse r =
        service.register(
            key,
            IdempotentOperationType.NOTIFICATION_CLIENT,
            employee,
            List.of("client:1", "client:2", "client:3"));

    assertThat(r.state()).isEqualTo(OperationState.PENDING);
    assertThat(r.counts().pending()).isEqualTo(3);

    OperationStatusResponse again =
        service.register(
            key,
            IdempotentOperationType.NOTIFICATION_CLIENT,
            employee,
            List.of("client:3", "client:2", "client:1"));
    assertThat(again.counts().pending()).isEqualTo(3);
  }

  @Test
  @DisplayName("registro com destinatários DIFERENTES para a mesma chave é recusado")
  void registroDiferenteRecusado() {
    String key = newKey();
    service.register(
        key, IdempotentOperationType.NOTIFICATION_CLIENT, employee, List.of("client:1"));

    assertThatThrownBy(
            () ->
                service.register(
                    key,
                    IdempotentOperationType.NOTIFICATION_CLIENT,
                    employee,
                    List.of("client:2")))
        .isInstanceOfSatisfying(
            OperationException.class,
            e -> assertThat(e.getCode()).isEqualTo("IDEMPOTENCY_KEY_REUSED"));
  }

  @Test
  @DisplayName("progresso real: contagens refletem processando, enviados, falhos e incertos")
  void progressoReal() {
    String key = newKey();
    service.register(
        key,
        IdempotentOperationType.NOTIFICATION_CLIENT,
        employee,
        List.of("client:1", "client:2", "client:3", "client:4"));
    Claim c1 = claim(key, employee, "client:1", "h1");
    Claim c2 = claim(key, employee, "client:2", "h2");
    Claim c3 = claim(key, employee, "client:3", "h3");
    service.succeed(c1.itemId(), "ok", null);
    service.fail(c2.itemId(), "recusado", null);
    service.unknown(c3.itemId(), "timeout", null);

    OperationStatusResponse s = service.status(key, employee);

    assertThat(s.counts().succeeded()).isEqualTo(1);
    assertThat(s.counts().failed()).isEqualTo(1);
    assertThat(s.counts().unknown()).isEqualTo(1);
    assertThat(s.counts().pending()).isEqualTo(1);
    assertThat(s.state()).isEqualTo(OperationState.PROCESSING);
    assertThat(s.items()).hasSize(4);
  }

  @Test
  @DisplayName("lote concluído com desfechos diferentes é PARTIAL; só incertos é UNKNOWN")
  void estadoFinalDoLote() {
    String partial = newKey();
    Claim a = claim(partial, employee, "client:1", "h");
    Claim b = claim(partial, employee, "client:2", "h");
    service.succeed(a.itemId(), "ok", null);
    service.unknown(b.itemId(), "timeout", null);
    assertThat(service.status(partial, employee).state()).isEqualTo(OperationState.PARTIAL);

    String unknown = newKey();
    Claim c = claim(unknown, employee, "client:1", "h");
    service.unknown(c.itemId(), "timeout", null);
    assertThat(service.status(unknown, employee).state()).isEqualTo(OperationState.UNKNOWN);
  }

  @Test
  @DisplayName("SEGURANÇA: consulta de operação alheia, inexistente ou malformada -> 404 idêntico")
  void consultaNaoVazaExistencia() {
    String key = newKey();
    claim(key, employee, "client:1", "h");

    for (String k : new String[] {key, newKey(), "x"}) {
      if (k.equals(key)) {
        continue;
      }
      assertThatThrownBy(() -> service.status(k, employee))
          .isInstanceOfSatisfying(
              OperationException.class,
              e -> assertThat(e.getCode()).isEqualTo("OPERATION_NOT_FOUND"));
    }
    // outro funcionário: não é dono nem gerente -> a mesma resposta de "não existe"
    assertThatThrownBy(() -> service.status(key, other))
        .isInstanceOfSatisfying(
            OperationException.class,
            e -> {
              assertThat(e.getCode()).isEqualTo("OPERATION_NOT_FOUND");
              assertThat(e.getMessage()).isEqualTo("Operação não encontrada.");
            });
    assertThatThrownBy(() -> service.cancel(key, other))
        .isInstanceOfSatisfying(
            OperationException.class,
            e -> assertThat(e.getCode()).isEqualTo("OPERATION_NOT_FOUND"));
  }

  @Test
  @DisplayName("SEGURANÇA: dono e gerente enxergam a operação")
  void donoEGerenteVeem() {
    String key = newKey();
    claim(key, employee, "client:1", "h");

    assertThat(service.status(key, employee).operationId()).isEqualTo(key);
    assertThat(service.status(key, manager).operationId()).isEqualTo(key);
  }

  @Test
  @DisplayName("SEGURANÇA: importação e contabilidade exigem gerente no registro")
  void tiposRestritosExigemGerente() {
    assertThatThrownBy(
            () ->
                service.register(
                    newKey(), IdempotentOperationType.STATEMENT_IMPORT, employee, List.of("bb:x")))
        .isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
    assertThat(
            service
                .register(
                    newKey(), IdempotentOperationType.STATEMENT_IMPORT, manager, List.of("bb:x"))
                .state())
        .isEqualTo(OperationState.PENDING);
  }

  // ---- cancelamento -------------------------------------------------------------------------

  @Test
  @DisplayName("CANCELAR: só o que não foi processado; o em processamento e o concluído ficam")
  void cancelarPreservaProcessadoEEmAndamento() {
    String key = newKey();
    service.register(
        key,
        IdempotentOperationType.NOTIFICATION_CLIENT,
        employee,
        List.of("client:1", "client:2", "client:3", "client:4"));
    Claim c1 = claim(key, employee, "client:1", "h1");
    Claim c2 = claim(key, employee, "client:2", "h2");
    service.succeed(c1.itemId(), "ok", null);

    OperationStatusResponse s = service.cancel(key, employee);

    assertThat(s.cancelRequested()).isTrue();
    assertThat(s.counts().succeeded()).isEqualTo(1); // já enviado: preservado
    assertThat(s.counts().processing()).isEqualTo(1); // em andamento: NÃO é retirado
    assertThat(s.counts().cancelled()).isEqualTo(2); // ainda não processados
    assertThat(statusOf(key, "client:2")).isEqualTo("PROCESSING");

    service.succeed(c2.itemId(), "ok", null);
    OperationStatusResponse fim = service.status(key, employee);
    assertThat(fim.state()).isEqualTo(OperationState.PARTIAL);
    assertThat(fim.counts().succeeded()).isEqualTo(2);
  }

  @Test
  @DisplayName("CANCELAR: depois do cancelamento, claim de item pendente NÃO executa")
  void claimAposCancelamentoNaoExecuta() {
    String key = newKey();
    service.register(
        key,
        IdempotentOperationType.NOTIFICATION_CLIENT,
        employee,
        List.of("client:1", "client:2"));
    service.cancel(key, employee);

    Claim c = claim(key, employee, "client:1", "h");

    assertThat(c.outcome()).isEqualTo(ClaimOutcome.CANCELLED);
    assertThat(service.status(key, employee).state()).isEqualTo(OperationState.CANCELLED);
  }

  @Test
  @DisplayName("CANCELAR: item criado DEPOIS do cancelamento (sem registro) também não executa")
  void itemNovoAposCancelamentoNaoExecuta() {
    String key = newKey();
    claim(key, employee, "client:1", "h"); // cria a operação
    service.cancel(key, employee);

    Claim late = claim(key, employee, "client:2", "h");

    assertThat(late.outcome()).isEqualTo(ClaimOutcome.CANCELLED);
    assertThat(statusOf(key, "client:2")).isEqualTo("CANCELLED");
  }

  @Test
  @DisplayName("CANCELAR: operação já concluída -> 409; repetir cancelamento é idempotente")
  void cancelarConcluidaERecusado() {
    String done = newKey();
    Claim c = claim(done, employee, "client:1", "h");
    service.succeed(c.itemId(), "ok", null);
    assertThatThrownBy(() -> service.cancel(done, employee))
        .isInstanceOfSatisfying(
            OperationException.class,
            e -> assertThat(e.getCode()).isEqualTo("OPERATION_NOT_CANCELLABLE"));

    String open = newKey();
    service.register(
        open, IdempotentOperationType.NOTIFICATION_CLIENT, employee, List.of("client:1"));
    service.cancel(open, employee);
    assertThat(service.cancel(open, employee).state()).isEqualTo(OperationState.CANCELLED);
  }

  @Test
  @DisplayName("CONCORRÊNCIA: cancelar enquanto o envio avança nunca cancela um item já assumido")
  void cancelarEnquantoEnviaNuncaCancelaOQueJaFoiAssumido() throws Exception {
    int total = 60;
    String key = newKey();
    List<String> refs = new ArrayList<>();
    for (int i = 0; i < total; i++) {
      refs.add("client:" + i);
    }
    service.register(key, IdempotentOperationType.NOTIFICATION_CLIENT, employee, refs);

    AtomicBoolean cancelled = new AtomicBoolean();
    List<Object> results =
        concurrently(
            2,
            n -> {
              if (n == 0) {
                List<Long> executed = new ArrayList<>();
                int cancelledCount = 0;
                for (String ref : refs) {
                  Claim c = claim(key, employee, ref, "h-" + ref);
                  if (c.outcome() == ClaimOutcome.EXECUTE) {
                    executed.add(c.itemId());
                    service.succeed(c.itemId(), "ok", null);
                  } else if (c.outcome() == ClaimOutcome.CANCELLED) {
                    cancelledCount++;
                  }
                }
                return Map.of("executed", executed.size(), "cancelled", cancelledCount);
              }
              try {
                Thread.sleep(5);
              } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
              }
              service.cancel(key, employee);
              cancelled.set(true);
              return Map.of();
            });

    @SuppressWarnings("unchecked")
    Map<String, Integer> sender = (Map<String, Integer>) results.get(0);
    OperationStatusResponse s = service.status(key, employee);
    // todo item ou foi enviado (SUCCEEDED) ou cancelado — nenhum ficou "meio cancelado"
    assertThat(s.counts().succeeded() + s.counts().cancelled()).isEqualTo(total);
    assertThat(
            s.counts().processing()
                + s.counts().pending()
                + s.counts().unknown()
                + s.counts().failed())
        .isZero();
    // o que o remetente executou é exatamente o que ficou SUCCEEDED (nada executado foi cancelado)
    assertThat(s.counts().succeeded()).isEqualTo(sender.get("executed"));
    assertThat(s.counts().cancelled()).isEqualTo(total - sender.get("executed"));
  }

  /**
   * Causa do deadlock intermitente (Etapa 6): a recuperação de PROCESSING antigo era um UPDATE que
   * varria o índice secundário (status, claimed_at) e travava, ao parar a varredura, a primeira
   * linha FORA do intervalo, isto é, o item recém-assumido de outra transação, primeiro no índice e
   * depois na PK. O {@code finish} trava na ordem inversa (PK e depois índice): ciclo. Aqui a linha
   * em voo fica travada (como um {@code finish} no meio da transação) e a recuperação, disparada
   * por qualquer {@code status}/{@code claim}/{@code cancel}, NÃO pode esperar por ela.
   */
  @Test
  @DisplayName("LOCKS: a recuperação não espera (nem trava) a linha PROCESSING recente em voo")
  void recuperacaoNaoEsperaLinhaEmVoo() throws Exception {
    String key = newKey();
    Claim emVoo = claim(key, employee, "client:1", "h");
    DataSource ds = jdbc.getDataSource();
    try (java.sql.Connection finalizador = ds.getConnection()) {
      finalizador.setAutoCommit(false);
      try (java.sql.PreparedStatement ps =
          finalizador.prepareStatement(
              "UPDATE idempotent_operation_item SET updated_at = updated_at WHERE id = ?")) {
        ps.setLong(1, emVoo.itemId());
        ps.executeUpdate(); // PK travada, como o `finish` antes de commitar
      }
      ExecutorService pool = Executors.newSingleThreadExecutor();
      try {
        Future<OperationStatusResponse> leitura = pool.submit(() -> service.status(key, employee));
        // com a causa original, isto bloqueia até o `innodb_lock_wait_timeout` (50 s)
        OperationStatusResponse s = leitura.get(10, TimeUnit.SECONDS);
        assertThat(s.counts().processing()).isEqualTo(1);
      } finally {
        finalizador.rollback();
        pool.shutdownNow();
      }
    }
  }

  // ---- recuperação e reinício ---------------------------------------------------------------

  @Test
  @DisplayName(
      "RECUPERAÇÃO: PROCESSING antigo vira UNKNOWN (nunca sucesso, nunca falha) e não reenvia")
  void processingAntigoViraUnknown() {
    String key = newKey();
    claim(key, employee, "client:1", "h");
    ReflectionTestUtils.setField(target, "processingTimeout", Duration.ZERO);

    OperationStatusResponse s = service.status(key, employee);

    assertThat(s.counts().unknown()).isEqualTo(1);
    assertThat(s.items().get(0).message()).contains("interrompido");
    assertThat(claim(key, employee, "client:1", "h").outcome()).isEqualTo(ClaimOutcome.REPLAY);
  }

  @Test
  @DisplayName("RECUPERAÇÃO: PROCESSING recente NÃO é marcado (a execução pode estar em curso)")
  void processingRecenteNaoETocado() {
    String key = newKey();
    claim(key, employee, "client:1", "h");

    assertThat(service.status(key, employee).counts().processing()).isEqualTo(1);
    assertThat(service.recoverAllStale()).isZero();
  }

  @Test
  @DisplayName("RECUPERAÇÃO: evidência tardia da própria execução converte UNKNOWN em resultado")
  void evidenciaTardiaConverteUnknown() {
    String key = newKey();
    Claim c = claim(key, employee, "client:1", "h");
    ReflectionTestUtils.setField(target, "processingTimeout", Duration.ZERO);
    service.status(key, employee); // recuperador marca UNKNOWN
    assertThat(statusOf(key, "client:1")).isEqualTo("UNKNOWN");

    assertThat(service.succeed(c.itemId(), "ok", null)).isTrue(); // a execução original terminou

    assertThat(statusOf(key, "client:1")).isEqualTo("SUCCEEDED");
  }

  @Test
  @DisplayName("RECUPERAÇÃO: UNKNOWN nunca regride um resultado já definido")
  void unknownNaoRegride() {
    String key = newKey();
    Claim c = claim(key, employee, "client:1", "h");
    service.succeed(c.itemId(), "ok", null);

    assertThat(service.unknown(c.itemId(), "tarde", null)).isFalse();
    assertThat(statusOf(key, "client:1")).isEqualTo("SUCCEEDED");
  }

  @Test
  @DisplayName("REINÍCIO: um segundo contexto (novo processo) enxerga o estado persistido")
  void estadoSobreviveAoReinicio() {
    String succeeded = newKey();
    String unknown = newKey();
    String processing = newKey();
    Claim a = claim(succeeded, employee, "client:1", "h");
    service.succeed(a.itemId(), "ok", "{\"emailStatus\":\"OK\"}");
    Claim b = claim(unknown, employee, "client:1", "h");
    service.unknown(b.itemId(), "timeout", null);
    claim(processing, employee, "client:1", "h"); // processo "morre" no meio do envio

    try (AnnotationConfigApplicationContext second =
        new AnnotationConfigApplicationContext(Config.class)) {
      IdempotentOperationService restarted = second.getBean(IdempotentOperationService.class);

      assertThat(restarted.status(succeeded, employee).state()).isEqualTo(OperationState.SUCCEEDED);
      assertThat(restarted.status(unknown, employee).state()).isEqualTo(OperationState.UNKNOWN);
      // repetição no processo novo: continua sem reenviar
      assertThat(
              restarted
                  .claim(
                      succeeded,
                      IdempotentOperationType.NOTIFICATION_CLIENT,
                      employee,
                      "client:1",
                      "h")
                  .outcome())
          .isEqualTo(ClaimOutcome.REPLAY);
      assertThat(
              restarted
                  .claim(
                      unknown,
                      IdempotentOperationType.NOTIFICATION_CLIENT,
                      employee,
                      "client:1",
                      "h")
                  .outcome())
          .isEqualTo(ClaimOutcome.REPLAY);
      // o que estava PROCESSING quando o processo caiu NÃO é executado de novo: fica em curso até
      // o prazo, e depois vira UNKNOWN (nunca reenviado)
      assertThat(
              restarted
                  .claim(
                      processing,
                      IdempotentOperationType.NOTIFICATION_CLIENT,
                      employee,
                      "client:1",
                      "h")
                  .outcome())
          .isEqualTo(ClaimOutcome.IN_PROGRESS);
      IdempotentOperationService restartedTarget = AopTestUtils.getUltimateTargetObject(restarted);
      ReflectionTestUtils.setField(restartedTarget, "processingTimeout", Duration.ZERO);
      assertThat(restarted.recoverAllStale()).isEqualTo(1);
      assertThat(restarted.status(processing, employee).state()).isEqualTo(OperationState.UNKNOWN);
    }
  }
}
