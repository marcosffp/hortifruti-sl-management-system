package com.hortifruti.sl.hortifruti.schema;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.hortifruti.sl.hortifruti.support.BancoMysql;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.FlywayException;
import org.junit.jupiter.api.Test;
import org.springframework.boot.jdbc.DataSourceBuilder;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.junit.jupiter.Testcontainers;

/**
 * Produção não baselina sozinha (auditoria do Grupo 6, achado G6-03).
 *
 * <p>O padrão comum liga {@code spring.flyway.baseline-on-migrate} com {@code baseline-version=11}.
 * Se a aplicação de produção apontasse para um banco com tabelas e SEM {@code
 * flyway_schema_history} (variável errada, restauração parcial), o Flyway marcaria a versão 11 como
 * aplicada e executaria V12–V40 sobre um esquema desconhecido. Aqui o Flyway é configurado com os
 * valores EFETIVOS do perfil {@code prod} (lidos de {@code application*.properties}, não copiados)
 * e deve recusar esse banco.
 */
@Testcontainers(disabledWithoutDocker = true)
class ProdFlywayBaselineMysqlTest {

  @Test
  void bancoComTabelasEmHistoricoDoFlywayERecusado() {
    new ApplicationContextRunner()
        .withInitializer(new ConfigDataApplicationContextInitializer())
        .withPropertyValues("spring.profiles.active=prod")
        .run(
            contexto -> {
              var env = contexto.getEnvironment();
              boolean baselineOnMigrate =
                  Boolean.parseBoolean(env.getProperty("spring.flyway.baseline-on-migrate"));
              String baselineVersion = env.getProperty("spring.flyway.baseline-version");

              assertThat(baselineOnMigrate).as("baseline-on-migrate em prod").isFalse();

              BancoMysql mysql = BancoMysql.novo();
              DataSource ds =
                  DataSourceBuilder.create()
                      .url(mysql.getJdbcUrl())
                      .username(mysql.getUsername())
                      .password(mysql.getPassword())
                      .build();
              // Banco "pré-existente": tem tabela, não tem flyway_schema_history.
              new JdbcTemplate(ds).execute("CREATE TABLE legado (id BIGINT PRIMARY KEY)");

              Flyway flyway =
                  Flyway.configure()
                      .dataSource(ds)
                      .locations("classpath:db/migration")
                      .baselineOnMigrate(baselineOnMigrate)
                      .baselineVersion(baselineVersion)
                      .load();

              assertThatThrownBy(flyway::migrate)
                  .isInstanceOf(FlywayException.class)
                  .hasMessageContaining("non-empty")
                  .hasMessageContaining("baseline");
              assertThat(
                      new JdbcTemplate(ds)
                          .queryForObject(
                              "select count(*) from information_schema.tables "
                                  + "where table_schema = database() "
                                  + "and table_name = 'flyway_schema_history'",
                              Integer.class))
                  .as("nada foi criado nem executado")
                  .isZero();
            });
  }
}
