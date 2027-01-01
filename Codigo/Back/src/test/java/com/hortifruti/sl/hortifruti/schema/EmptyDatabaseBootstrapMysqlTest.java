package com.hortifruti.sl.hortifruti.schema;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.hortifruti.sl.hortifruti.support.BancoMysql;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.Statement;
import java.util.Arrays;
import java.util.Map;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.FlywayException;
import org.flywaydb.core.api.MigrationInfo;
import org.flywaydb.core.api.MigrationState;
import org.junit.jupiter.api.Test;
import org.springframework.boot.jdbc.DataSourceBuilder;
import org.springframework.core.io.FileSystemResource;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.testcontainers.junit.jupiter.Testcontainers;

/**
 * Como subir o banco a partir do ZERO (auditoria do Grupo 6, achado G6-01).
 *
 * <p><b>O fato.</b> As migrations V1–V40 sozinhas NÃO constroem um banco vazio: V2–V14 têm guarda
 * por {@code INFORMATION_SCHEMA} (assumem que o Hibernate criou as tabelas), mas a V23 faz {@code
 * ALTER TABLE combined_scores} sem guarda e a tabela não existe. O primeiro teste fixa isso, em
 * MySQL 9.7 real (o mesmo de produção), para que a limitação deixe de ser só um comentário em
 * {@code application.properties}.
 *
 * <p><b>O caminho suportado.</b> O esquema real de produção após V27 está versionado em {@code
 * src/test/resources/schema/schema-producao-2026-12-15.sql}. O segundo teste executa exatamente o
 * procedimento documentado no README: banco vazio, carga do esquema, remoção do {@code
 * flyway_schema_history} vazio do dump, baseline na versão 27 (a mesma configuração que a aplicação
 * lê: {@code spring.flyway.baseline-on-migrate} + {@code spring.flyway.baseline-version}), migrate
 * de V28 a V40 e validação do Hibernate ({@code hbm2ddl=validate}) contra as entidades.
 *
 * <p>Nenhuma migration é alterada: editá-las mudaria o checksum e quebraria a produção.
 */
@Testcontainers(disabledWithoutDocker = true)
class EmptyDatabaseBootstrapMysqlTest {

  private static final Path SCHEMA_PRODUCAO =
      Path.of("src", "test", "resources", "schema", "schema-producao-2026-12-15.sql");

  private static final String BASELINE = "27";

  private static DataSource dataSource(BancoMysql mysql) {
    return DataSourceBuilder.create()
        .url(mysql.getJdbcUrl())
        .username(mysql.getUsername())
        .password(mysql.getPassword())
        .build();
  }

  @Test
  void migrationsSozinhasNaoConstroemBancoVazio() {
    Flyway flyway =
        Flyway.configure()
            .dataSource(dataSource(BancoMysql.novo()))
            .locations("classpath:db/migration")
            .load();

    assertThatThrownBy(flyway::migrate)
        .as("sem o esquema inicial, a V23 não encontra combined_scores")
        .isInstanceOf(FlywayException.class)
        .hasMessageContaining("V23")
        .hasMessageContaining("combined_scores");
  }

  @Test
  void bancoVazioMaisEsquemaDeProducaoChegaNaV40EBateComAsEntidades() throws Exception {
    DataSource ds = dataSource(BancoMysql.novo());
    carregarEsquemaDeProducao(ds);

    // Mesma configuração que a aplicação lê em application.properties; só a versão muda (11 -> 27),
    // que é o que o README manda passar na primeira execução (SPRING_FLYWAY_BASELINE_VERSION=27).
    Flyway flyway =
        Flyway.configure()
            .dataSource(ds)
            .locations("classpath:db/migration")
            .baselineOnMigrate(true)
            .baselineVersion(BASELINE)
            .load();

    var resultado = flyway.migrate();

    assertThat(resultado.success).isTrue();
    assertThat(resultado.migrationsExecuted).as("V28..V40").isEqualTo(13);
    assertThat(flyway.info().current().getVersion().getVersion()).isEqualTo("40");
    assertThat(flyway.info().pending()).isEmpty();
    assertThat(Arrays.stream(flyway.info().applied()).map(MigrationInfo::getState))
        .allMatch(estado -> estado == MigrationState.SUCCESS || estado == MigrationState.BASELINE);
    flyway.validate();

    validarEntidadesContraOEsquema(ds);
  }

  /** Passos do README: carga do dump (FKs suspensas) e descarte do histórico vazio que ele traz. */
  private static void carregarEsquemaDeProducao(DataSource ds) throws Exception {
    try (Connection c = ds.getConnection()) {
      try (Statement st = c.createStatement()) {
        // O dump está em ordem alfabética e tem FKs para tabelas ainda não criadas (mysqldump).
        st.execute("SET FOREIGN_KEY_CHECKS=0");
      }
      ScriptUtils.executeSqlScript(c, new FileSystemResource(SCHEMA_PRODUCAO));
      try (Statement st = c.createStatement()) {
        st.execute("SET FOREIGN_KEY_CHECKS=1");
        // Com o histórico vazio existente o Flyway recusa baselinar; sem ele, baselina sozinho.
        st.execute("DROP TABLE flyway_schema_history");
      }
    }
  }

  /** Mesma fábrica do {@code SchemaValidationTest}: se sobe, o esquema bate com as entidades. */
  private static void validarEntidadesContraOEsquema(DataSource ds) {
    LocalContainerEntityManagerFactoryBean factory = new LocalContainerEntityManagerFactoryBean();
    factory.setDataSource(ds);
    factory.setPackagesToScan("com.hortifruti.sl.hortifruti.model");
    factory.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
    factory.setJpaPropertyMap(
        Map.of(
            "hibernate.hbm2ddl.auto", "validate",
            "hibernate.physical_naming_strategy",
                "org.hibernate.boot.model.naming.CamelCaseToUnderscoresNamingStrategy",
            "hibernate.implicit_naming_strategy",
                "org.springframework.boot.hibernate.SpringImplicitNamingStrategy"));
    factory.afterPropertiesSet();
    try {
      assertThat(factory.getObject().getMetamodel().getEntities()).isNotEmpty();
    } finally {
      factory.getObject().close();
    }
  }
}
