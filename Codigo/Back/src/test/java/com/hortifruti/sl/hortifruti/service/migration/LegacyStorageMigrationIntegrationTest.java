package com.hortifruti.sl.hortifruti.service.migration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.hortifruti.sl.hortifruti.repository.finance.StatementRepository;
import com.hortifruti.sl.hortifruti.repository.invoice.FiscalNoteXmlStorageRepository;
import com.hortifruti.sl.hortifruti.service.storage.R2StorageService;
import jakarta.persistence.EntityManagerFactory;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.boot.jdbc.DataSourceBuilder;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.springframework.transaction.PlatformTransactionManager;

/**
 * Roda o migrador com Spring Data + Hibernate + MySQL reais (R2 simulado em memória): prova que as
 * consultas sobre LONGTEXT/LONGBLOB, a gravação do {@code object_key} e o esvaziamento da coluna
 * legada funcionam no banco. Só roda com {@code -Dschema.validate.url=...} (banco migrado).
 */
@EnabledIfSystemProperty(named = "schema.validate.url", matches = ".+")
class LegacyStorageMigrationIntegrationTest {

  static final Map<String, byte[]> BUCKET = new HashMap<>();

  @Configuration
  @EnableJpaRepositories(
      basePackageClasses = {FiscalNoteXmlStorageRepository.class, StatementRepository.class})
  static class Config {
    @Bean
    DataSource dataSource() {
      return DataSourceBuilder.create()
          .url(System.getProperty("schema.validate.url"))
          .username(System.getProperty("schema.validate.user", "root"))
          .password(System.getProperty("schema.validate.password", ""))
          .build();
    }

    @Bean
    LocalContainerEntityManagerFactoryBean entityManagerFactory(DataSource dataSource) {
      LocalContainerEntityManagerFactoryBean f = new LocalContainerEntityManagerFactoryBean();
      f.setDataSource(dataSource);
      f.setPackagesToScan("com.hortifruti.sl.hortifruti.model");
      f.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
      f.setJpaPropertyMap(
          Map.of(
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
    R2StorageService r2() {
      R2StorageService r2 = mock(R2StorageService.class);
      when(r2.upload(any(), anyString(), anyString()))
          .thenAnswer(
              inv -> {
                BUCKET.put(inv.getArgument(1), inv.getArgument(0));
                return inv.getArgument(1);
              });
      when(r2.download(anyString())).thenAnswer(inv -> BUCKET.get(inv.<String>getArgument(0)));
      return r2;
    }

    @Bean
    LegacyStorageMigrationService service(
        FiscalNoteXmlStorageRepository xml,
        StatementRepository statements,
        R2StorageService r2,
        PlatformTransactionManager tm) {
      return new LegacyStorageMigrationService(xml, statements, r2, tm, "teste");
    }
  }

  @Test
  void migraXmlEPdfLegadosNoBancoReal() {
    try (AnnotationConfigApplicationContext ctx =
        new AnnotationConfigApplicationContext(Config.class)) {
      JdbcTemplate jdbc = new JdbcTemplate(ctx.getBean(DataSource.class));
      jdbc.update("DELETE FROM fiscal_note_xml_storage WHERE ref = 'it-legado'");
      jdbc.update("DELETE FROM statements WHERE name = 'it-legado'");
      jdbc.update(
          "INSERT INTO fiscal_note_xml_storage (ref, nf_number, client_name, total_value,"
              + " issued_at, xml_content, created_at, status)"
              + " VALUES ('it-legado','NF-1','C',10,'2026-01-01','<nfe>çã</nfe>',NOW(),'ACTIVE')");
      jdbc.update(
          "INSERT INTO statements (name, file_path, bank, origin, created_at, updated_at)"
              + " VALUES ('it-legado', ?, 'SICOOB', 'PDF_UPLOAD', NOW(), NOW())",
          (Object) new byte[] {10, 20, 30});

      LegacyStorageMigrationService service = ctx.getBean(LegacyStorageMigrationService.class);

      var dry = service.migrate(true);
      assertThat(dry.fiscalXml().candidates()).isGreaterThanOrEqualTo(1);
      assertThat(
              jdbc.queryForObject(
                  "SELECT COUNT(*) FROM fiscal_note_xml_storage WHERE ref='it-legado'"
                      + " AND xml_content IS NOT NULL",
                  Integer.class))
          .isEqualTo(1);

      var real = service.migrate(false);
      assertThat(real.fiscalXml().failed()).isZero();
      assertThat(real.statements().failed()).isZero();

      Map<String, Object> xml =
          jdbc.queryForMap(
              "SELECT xml_content, object_key FROM fiscal_note_xml_storage WHERE ref='it-legado'");
      assertThat(xml.get("xml_content")).isNull();
      String xmlKey = (String) xml.get("object_key");
      assertThat(new String(BUCKET.get(xmlKey), StandardCharsets.UTF_8)).isEqualTo("<nfe>çã</nfe>");

      Map<String, Object> st =
          jdbc.queryForMap("SELECT file_path, object_key FROM statements WHERE name='it-legado'");
      assertThat(st.get("file_path")).isNull();
      assertThat(BUCKET.get((String) st.get("object_key"))).containsExactly(10, 20, 30);

      var again = service.migrate(false);
      assertThat(again.fiscalXml().candidates()).isZero();
      assertThat(again.statements().candidates()).isZero();

      jdbc.update("DELETE FROM fiscal_note_xml_storage WHERE ref = 'it-legado'");
      jdbc.update("DELETE FROM statements WHERE name = 'it-legado'");
    }
  }
}
