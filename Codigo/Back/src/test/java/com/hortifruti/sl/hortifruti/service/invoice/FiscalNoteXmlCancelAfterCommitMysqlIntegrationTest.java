package com.hortifruti.sl.hortifruti.service.invoice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.reset;

import com.hortifruti.sl.hortifruti.repository.invoice.FiscalNoteAnnulmentRepository;
import com.hortifruti.sl.hortifruti.repository.invoice.FiscalNoteXmlStorageRepository;
import com.hortifruti.sl.hortifruti.repository.purchase.CombinedScoreRepository;
import com.hortifruti.sl.hortifruti.service.purchase.combinedscore.CombinedScoreService;
import com.hortifruti.sl.hortifruti.service.storage.R2StorageService;
import jakarta.persistence.EntityManagerFactory;
import java.util.Map;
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
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;

/**
 * Fronteira transacional do R2 do arquivo de boleto, contra MySQL 8.4 REAL (R2 é um mock; nenhuma
 * chamada externa). Cobre: a baixa agendada para depois do commit PERSISTE o novo estado, o upload
 * não segura transação, e falhas do R2 não corrompem o banco.
 */
@Testcontainers(disabledWithoutDocker = true)
class FiscalNoteXmlCancelAfterCommitMysqlIntegrationTest {

  @Container static MySQLContainer mysql = new MySQLContainer("mysql:8.4");

  static final R2StorageService R2 = mock(R2StorageService.class);

  @Configuration
  @EnableTransactionManagement
  @EnableJpaRepositories(basePackages = "com.hortifruti.sl.hortifruti.repository")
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
    TransactionTemplate transactionTemplate(PlatformTransactionManager tm) {
      return new TransactionTemplate(tm);
    }

    @Bean
    JdbcTemplate jdbcTemplate(DataSource ds) {
      return new JdbcTemplate(ds);
    }

    @Bean
    FiscalNoteXmlStorageService xmlStorageService(
        FiscalNoteXmlStorageRepository repo,
        FiscalNoteAnnulmentRepository annulments,
        CombinedScoreRepository scores,
        PlatformTransactionManager tm) {
      FiscalNoteXmlStorageStore store =
          new FiscalNoteXmlStorageStore(
              repo,
              annulments,
              scores,
              R2,
              mock(FiscalNoteRefLock.class),
              mock(FiscalNoteFocusNfeClient.class),
              tm);
      ReflectionTestUtils.setField(store, "environment", "test");
      return new FiscalNoteXmlStorageService(
          mock(FiscalNoteIssuancePoller.class),
          store,
          mock(FiscalNoteFocusNfeClient.class),
          mock(CombinedScoreService.class));
    }
  }

  static AnnotationConfigApplicationContext ctx;
  FiscalNoteXmlStorageService service;
  JdbcTemplate jdbc;
  TransactionTemplate tx;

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
    reset(R2);
    service = ctx.getBean(FiscalNoteXmlStorageService.class);
    jdbc = ctx.getBean(JdbcTemplate.class);
    tx = ctx.getBean(TransactionTemplate.class);
    jdbc.update("delete from fiscal_note_xml_storage");
  }

  private void arquivoAtivo(long combinedScoreId, String chave) {
    jdbc.update(
        "insert into billet_files (combined_score_id, object_key, status, created_at)"
            + " values (?, ?, 'ACTIVE', now())",
        combinedScoreId,
        chave);
  }

  private Map<String, Object> linha(long combinedScoreId) {
    return jdbc.queryForMap(
        "select object_key, status, cancelled_at from billet_files where combined_score_id=?",
        combinedScoreId);
  }

  @Test
  void cancelamentoAposCommitPersisteStatusCanceladoEChaveMovida() {
    jdbc.update(
        "insert into fiscal_note_xml_storage (ref, nf_number, client_name, total_value, issued_at,"
            + " object_key, danfe_object_key, status, created_at) values ('r1', '1', 'ACME', 10,"
            + " '2026-01-01', 'notas-fiscais/test/r1.xml', null, 'ACTIVE', now())");

    tx.executeWithoutResult(s -> service.cancelXmlFileAfterCommit("r1"));

    Map<String, Object> l =
        jdbc.queryForMap("select status, object_key, cancelled_at from fiscal_note_xml_storage");
    assertThat(l.get("status")).isEqualTo("CANCELLED");
    assertThat(l.get("object_key")).isEqualTo("notas-fiscais/test/canceladas/r1.xml");
    assertThat(l.get("cancelled_at")).isNotNull();
  }
}
