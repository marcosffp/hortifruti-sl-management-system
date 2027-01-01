package com.hortifruti.sl.hortifruti.schema;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.boot.jdbc.DataSourceBuilder;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;

/**
 * Valida (hbm2ddl=validate) todas as entidades contra um MySQL real — use com uma CÓPIA do esquema
 * de produção antes de travar o prod em {@code validate} (C-01). Só roda quando {@code
 * schema.validate.url} é informada, p.ex.:
 *
 * <pre>
 * mvn test -Dtest=SchemaValidationTest -Dschema.validate.url=jdbc:mysql://localhost:3399/hf \
 *   -Dschema.validate.user=root -Dschema.validate.password=test
 * </pre>
 *
 * Com {@code -Dschema.validate.mode=create} cria o esquema do zero num banco VAZIO (para conferir o
 * que o Hibernate gera num banco novo). Usa as mesmas estratégias de nome do Spring Boot
 * (snake_case). Se a fábrica sobe, o esquema bate com as entidades; se não, a exceção aponta a
 * tabela/coluna divergente.
 */
@EnabledIfSystemProperty(named = "schema.validate.url", matches = ".+")
class SchemaValidationTest {

  @Test
  void esquemaBateComAsEntidades() {
    DataSource dataSource =
        DataSourceBuilder.create()
            .url(System.getProperty("schema.validate.url"))
            .username(System.getProperty("schema.validate.user", "root"))
            .password(System.getProperty("schema.validate.password", ""))
            .build();

    LocalContainerEntityManagerFactoryBean factory = new LocalContainerEntityManagerFactoryBean();
    factory.setDataSource(dataSource);
    factory.setPackagesToScan("com.hortifruti.sl.hortifruti.model");
    factory.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
    factory.setJpaPropertyMap(
        Map.of(
            "hibernate.hbm2ddl.auto", System.getProperty("schema.validate.mode", "validate"),
            "hibernate.physical_naming_strategy",
                "org.hibernate.boot.model.naming.CamelCaseToUnderscoresNamingStrategy",
            "hibernate.implicit_naming_strategy",
                "org.springframework.boot.hibernate.SpringImplicitNamingStrategy"));
    factory.afterPropertiesSet();

    assertThat(factory.getObject().getMetamodel().getEntities()).isNotEmpty();
    factory.getObject().close();
  }
}
