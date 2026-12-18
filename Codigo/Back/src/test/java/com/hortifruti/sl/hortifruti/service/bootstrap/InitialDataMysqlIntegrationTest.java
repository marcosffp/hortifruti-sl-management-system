package com.hortifruti.sl.hortifruti.service.bootstrap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.hortifruti.sl.hortifruti.repository.UserRepository;
import com.hortifruti.sl.hortifruti.repository.climate.ClimateProductRepository;
import com.hortifruti.sl.hortifruti.repository.freight.FreightConfigRepository;
import jakarta.persistence.EntityManagerFactory;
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
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;

/**
 * Atomicidade e idempotência dos dados iniciais contra MySQL 8.4 REAL (descartável, dados
 * fictícios), com os proxies transacionais do Spring (perfil {@code prod}: cria o gerente
 * bootstrap). Falhas no meio da reposição do catálogo são provocadas por uma trigger no banco.
 */
@Testcontainers(disabledWithoutDocker = true)
class InitialDataMysqlIntegrationTest {

  @Container
  static MySQLContainer mysql =
      new MySQLContainer("mysql:8.4").withCommand("--log-bin-trust-function-creators=1");

  @Configuration
  @EnableTransactionManagement
  @EnableJpaRepositories(
      basePackageClasses = {UserRepository.class, ClimateProductRepository.class})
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
    PasswordEncoder passwordEncoder() {
      return new BCryptPasswordEncoder(4);
    }

    @Bean
    InitialDataService initialDataService(
        UserRepository u,
        PasswordEncoder p,
        ClimateProductRepository c,
        FreightConfigRepository f,
        org.springframework.core.env.Environment e) {
      return new InitialDataService(u, p, c, f, e);
    }

    @Bean
    InitialDataInitializer initialDataInitializer(InitialDataService s) {
      return new InitialDataInitializer(s);
    }
  }

  static final String SENHA_BOOTSTRAP = "Ficticia#Boot1";

  static AnnotationConfigApplicationContext ctx;
  JdbcTemplate jdbc;
  InitialDataInitializer runner;
  InitialDataService service;

  @BeforeAll
  static void sobe() {
    ctx = new AnnotationConfigApplicationContext();
    ctx.getEnvironment().setActiveProfiles("prod");
    // Senha FICTÍCIA do administrador inicial (em produção vem de BOOTSTRAP_ADMIN_PASSWORD).
    ctx.getEnvironment()
        .getPropertySources()
        .addFirst(
            new org.springframework.core.env.MapPropertySource(
                "bootstrap-teste", Map.of("bootstrap.admin.password", SENHA_BOOTSTRAP)));
    ctx.register(Config.class);
    ctx.refresh();
  }

  @AfterAll
  static void desce() {
    ctx.close();
  }

  @BeforeEach
  void limpar() {
    jdbc = ctx.getBean(JdbcTemplate.class);
    runner = ctx.getBean(InitialDataInitializer.class);
    service = ctx.getBean(InitialDataService.class);
    jdbc.execute("drop trigger if exists falha_na_insercao");
    jdbc.update("delete from products");
    jdbc.update("delete from freight_config");
    jdbc.update("delete from users");
  }

  private int contar(String tabela) {
    return jdbc.queryForObject("select count(*) from " + tabela, Integer.class);
  }

  private void falharNaInsercaoApos(int linhas) {
    jdbc.execute(
        "create trigger falha_na_insercao before insert on products for each row begin"
            + " if (select count(*) from products) >= "
            + linhas
            + " then signal sqlstate '45000' set message_text = 'falha simulada'; end if; end");
  }

  private void inserirProduto(String nome, String picos) {
    jdbc.update(
        "insert into products (name, temperature_category, peak_sales_months, low_sales_months)"
            + " values (?, 'FRIO', ?, 'JANEIRO')",
        nome,
        picos);
  }

  @Test
  void bancoVazioCriaGerenteCatalogoDe27EFretePadrao() {
    runner.run();

    assertThat(contar("users")).isEqualTo(1);
    Map<String, Object> admin =
        jdbc.queryForMap("select username, role, must_change_password from users");
    assertThat(admin).containsEntry("username", "admin").containsEntry("role", "MANAGER");
    assertThat(admin.get("must_change_password")).isIn(true, 1, 1L);
    // A senha da variável é gravada como hash BCrypt (nunca em claro) e autentica de fato.
    String hash = jdbc.queryForObject("select password from users", String.class);
    assertThat(hash).startsWith("$2").isNotEqualTo(SENHA_BOOTSTRAP);
    assertThat(new BCryptPasswordEncoder(4).matches(SENHA_BOOTSTRAP, hash)).isTrue();
    assertThat(contar("products")).isEqualTo(27);
    assertThat(contar("freight_config")).isEqualTo(1);
  }

  @Test
  void bancoComUsuariosExistentesNaoCriaOutroMasCompletaOResto() {
    jdbc.update(
        "insert into users (username, password, role, position, must_change_password, created_at, updated_at)"
            + " values ('existente', 'hash', 'EMPLOYEE', 'Cargo', 0, now(), now())");

    runner.run();

    assertThat(jdbc.queryForList("select username from users", String.class))
        .containsExactly("existente");
    assertThat(contar("products")).isEqualTo(27);
    assertThat(contar("freight_config")).isEqualTo(1);
  }

  @Test
  void catalogoCompletoNaoEhTocadoEmReexecucoes() {
    runner.run();
    long maxId = jdbc.queryForObject("select max(id) from products", Long.class);

    runner.run();
    runner.run();

    assertThat(contar("products")).isEqualTo(27);
    assertThat(jdbc.queryForObject("select max(id) from products", Long.class)).isEqualTo(maxId);
    assertThat(contar("users")).isEqualTo(1);
    assertThat(contar("freight_config")).isEqualTo(1);
  }

  @Test
  void catalogoIncompletoMasValidoPreservaOExistente() {
    inserirProduto("SO_ESTE", "MAIO");

    runner.run();

    assertThat(jdbc.queryForList("select name from products", String.class))
        .containsExactly("SO_ESTE");
  }

  @Test
  void catalogoComListaDePicoVaziaEhReposto() {
    inserirProduto("VAZIO", "");

    runner.run();

    assertThat(contar("products")).isEqualTo(27);
    assertThat(jdbc.queryForList("select name from products where name='VAZIO'")).isEmpty();
  }

  @Test
  void catalogoComDadoIlegivelEhReposto() {
    inserirProduto("ILEGIVEL", "MES_QUE_NAO_EXISTE");

    runner.run();

    assertThat(contar("products")).isEqualTo(27);
    assertThat(jdbc.queryForList("select name from products where name='ILEGIVEL'")).isEmpty();
  }

  @Test
  void falhaNoMeioDaReposicaoReverteTudoEMantemOCatalogoOriginal() {
    inserirProduto("CORROMPIDO_A", "");
    inserirProduto("CORROMPIDO_B", "");
    falharNaInsercaoApos(10);

    assertThatThrownBy(() -> service.replaceCatalog()).hasMessageContaining("falha simulada");

    // rollback completo: nem o delete nem os ~8 inserts anteriores à falha ficaram
    assertThat(jdbc.queryForList("select name from products order by name", String.class))
        .containsExactly("CORROMPIDO_A", "CORROMPIDO_B");
  }

  @Test
  void falhaNaPopulacaoInicialNaoDeixaCatalogoParcial() {
    falharNaInsercaoApos(10);

    assertThatThrownBy(() -> service.populateCatalogIfEmpty())
        .hasMessageContaining("falha simulada");

    assertThat(contar("products")).isZero();
  }

  @Test
  void novaExecucaoAposFalhaRecuperaOCatalogoCompleto() {
    inserirProduto("CORROMPIDO", "");
    falharNaInsercaoApos(10);
    assertThatThrownBy(() -> runner.run()).hasMessageContaining("falha simulada");
    assertThat(contar("products")).isEqualTo(1);

    jdbc.execute("drop trigger falha_na_insercao");
    runner.run();

    assertThat(contar("products")).isEqualTo(27);
    assertThat(contar("users")).isEqualTo(1);
  }

  /**
   * A subida é de uma única JVM; duas instâncias simultâneas (deploy com 2 réplicas) são o único
   * jeito de rodar isto em paralelo. Garantias verificadas: a unicidade de {@code username} impede
   * dois gerentes e cada lote do catálogo é atômico (a contagem final é sempre múltiplo de 27 —
   * nunca um lote parcial). NÃO há garantia de catálogo único entre instâncias simultâneas (não
   * existe UNIQUE em products.name); isso fica registrado como limitação conhecida.
   */
  @Test
  void execucoesConcorrentesNuncaDeixamLoteParcialNemDoisGerentes() throws Exception {
    ExecutorService pool = Executors.newFixedThreadPool(2);
    CyclicBarrier largada = new CyclicBarrier(2);
    List<Future<?>> fs =
        List.of(pool.submit(() -> executar(largada)), pool.submit(() -> executar(largada)));
    for (Future<?> f : fs) {
      f.get(60, TimeUnit.SECONDS);
    }
    pool.shutdownNow();

    assertThat(contar("users")).isEqualTo(1);
    assertThat(contar("products") % 27).isZero();
    assertThat(contar("products")).isGreaterThanOrEqualTo(27);
  }

  private Object executar(CyclicBarrier largada) throws Exception {
    largada.await(20, TimeUnit.SECONDS);
    try {
      runner.run();
    } catch (RuntimeException e) {
      return e; // perdedor da corrida pelo username único: aceitável, o lote foi revertido
    }
    return null;
  }
}
