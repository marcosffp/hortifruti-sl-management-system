package com.hortifruti.sl.hortifruti.service.billet;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;

import com.hortifruti.sl.hortifruti.repository.billet.BilletFileRepository;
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
class BilletFileStorageMysqlIntegrationTest {

  @Container static MySQLContainer mysql = new MySQLContainer("mysql:8.4");

  static final R2StorageService R2 = mock(R2StorageService.class);

  @Configuration
  @EnableTransactionManagement
  @EnableJpaRepositories(basePackageClasses = BilletFileRepository.class)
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
    BilletFileStorageService billetFileStorageService(
        BilletFileRepository repo, PlatformTransactionManager tm) {
      BilletFileStorageService s = new BilletFileStorageService(R2, repo, tm);
      ReflectionTestUtils.setField(s, "environment", "test");
      return s;
    }
  }

  static AnnotationConfigApplicationContext ctx;
  BilletFileStorageService service;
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
    service = ctx.getBean(BilletFileStorageService.class);
    jdbc = ctx.getBean(JdbcTemplate.class);
    tx = ctx.getBean(TransactionTemplate.class);
    jdbc.update("delete from billet_files");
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
  void baixaAgendadaParaDepoisDoCommitPersisteOEstadoCancelado() {
    arquivoAtivo(1L, "boletos/test/1/x.pdf");

    tx.executeWithoutResult(s -> service.cancelBilletFileAfterCommit(1L));

    verify(R2).moveToCancelled("boletos/test/1/x.pdf", "boletos/test/cancelados/1/x.pdf");
    Map<String, Object> l = linha(1L);
    assertThat(l.get("status")).isEqualTo("CANCELLED");
    assertThat(l.get("object_key")).isEqualTo("boletos/test/cancelados/1/x.pdf");
    assertThat(l.get("cancelled_at")).isNotNull();
  }

  @Test
  void baixaAgendadaNaoExecutaSeATransacaoDoChamadorFazRollback() {
    arquivoAtivo(2L, "boletos/test/2/x.pdf");

    assertThatThrownBy(
            () ->
                tx.executeWithoutResult(
                    s -> {
                      service.cancelBilletFileAfterCommit(2L);
                      throw new IllegalStateException("rollback do chamador");
                    }))
        .isInstanceOf(IllegalStateException.class);

    verify(R2, never()).moveToCancelled(anyString(), anyString());
    assertThat(linha(2L).get("status")).isEqualTo("ACTIVE");
  }

  @Test
  void baixaForaDeTransacaoTambemPersiste() {
    arquivoAtivo(3L, "boletos/test/3/x.pdf");

    service.cancelBilletFileAfterCommit(3L);

    assertThat(linha(3L).get("status")).isEqualTo("CANCELLED");
  }

  @Test
  void falhaDoR2NaBaixaNaoAlteraOBancoENaoPropaga() {
    arquivoAtivo(4L, "boletos/test/4/x.pdf");
    doThrow(new RuntimeException("r2 fora")).when(R2).moveToCancelled(anyString(), anyString());

    tx.executeWithoutResult(s -> service.cancelBilletFileAfterCommit(4L));

    assertThat(linha(4L).get("status")).isEqualTo("ACTIVE");
    assertThat(linha(4L).get("object_key")).isEqualTo("boletos/test/4/x.pdf");
  }

  @Test
  void uploadDoPdfNaoAbreTransacaoELinhaSoApareceDepoisDoUpload() {
    org.mockito.Mockito.doAnswer(
            inv -> {
              // no instante do upload não pode haver transação ativa nem linha gravada
              assertThat(
                      org.springframework.transaction.support.TransactionSynchronizationManager
                          .isActualTransactionActive())
                  .isFalse();
              assertThat(jdbc.queryForObject("select count(*) from billet_files", Integer.class))
                  .isZero();
              return "k";
            })
        .when(R2)
        .upload(any(), anyString(), anyString());

    service.saveBilletFile(5L, new byte[] {1});

    assertThat(linha(5L).get("status")).isEqualTo("ACTIVE");
  }

  @Test
  void falhaDoUploadNaoDeixaLinhaNemSeEscondeEReaproveitaArquivoAtivo() {
    doThrow(new RuntimeException("r2 fora")).when(R2).upload(any(), anyString(), anyString());

    assertThatThrownBy(() -> service.saveBilletFile(6L, new byte[] {1}))
        .hasMessageContaining("r2 fora");
    assertThat(jdbc.queryForObject("select count(*) from billet_files", Integer.class)).isZero();

    reset(R2);
    service.saveBilletFile(6L, new byte[] {1});
    service.saveBilletFile(6L, new byte[] {1}); // idempotente: reaproveita o ativo
    assertThat(jdbc.queryForObject("select count(*) from billet_files", Integer.class))
        .isEqualTo(1);
  }
}
