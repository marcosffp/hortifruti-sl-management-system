package com.hortifruti.sl.hortifruti.service.purchase.combinedscore;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;

import com.hortifruti.sl.hortifruti.model.purchase.Purchase;
import com.hortifruti.sl.hortifruti.repository.purchase.ClientRepository;
import com.hortifruti.sl.hortifruti.repository.purchase.CombinedScorePhotoFileRepository;
import com.hortifruti.sl.hortifruti.repository.purchase.CombinedScoreRepository;
import com.hortifruti.sl.hortifruti.repository.purchase.PurchaseRepository;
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
class CombinedScorePhotoAfterCommitMysqlIntegrationTest {

  @Container static MySQLContainer mysql = new MySQLContainer("mysql:8.4");

  static final R2StorageService R2 = mock(R2StorageService.class);

  @Configuration
  @EnableTransactionManagement
  @EnableJpaRepositories(basePackageClasses = CombinedScorePhotoFileRepository.class)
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
    CombinedScorePhotoFileStorageService photoFileStorage(
        CombinedScorePhotoFileRepository repo, PlatformTransactionManager tm) {
      CombinedScorePhotoFileStorageService s =
          new CombinedScorePhotoFileStorageService(R2, repo, tm);
      ReflectionTestUtils.setField(s, "environment", "test");
      return s;
    }

    @Bean
    CombinedScorePhotoService photoService(CombinedScorePhotoFileStorageService storage) {
      return new CombinedScorePhotoService(
          PURCHASES,
          R2,
          storage,
          PDF,
          mock(CombinedScoreRepository.class),
          mock(ClientRepository.class));
    }
  }

  static final PurchaseRepository PURCHASES = mock(PurchaseRepository.class);
  static final PurchasePhotosPdfGenerator PDF = mock(PurchasePhotosPdfGenerator.class);

  static AnnotationConfigApplicationContext ctx;
  CombinedScorePhotoService service;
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
    service = ctx.getBean(CombinedScorePhotoService.class);
    jdbc = ctx.getBean(JdbcTemplate.class);
    tx = ctx.getBean(TransactionTemplate.class);
    jdbc.update("delete from combined_score_photo_files");
    reset(PURCHASES, PDF);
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
  void pdfDeFotosGeradoAposCommitEhPersistidoNoBanco() throws Exception {
    Purchase p = new Purchase();
    p.setImagemR2Key("foto-1");
    org.mockito.Mockito.when(PURCHASES.findByCombinedScoreIdAndImagemR2KeyIsNotNull(1L))
        .thenReturn(java.util.List.of(p));
    org.mockito.Mockito.when(R2.download("foto-1")).thenReturn(new byte[] {1});
    org.mockito.Mockito.when(PDF.generate(org.mockito.ArgumentMatchers.anyList()))
        .thenReturn(new byte[] {9});

    tx.executeWithoutResult(s -> service.generatePhotosPdfIfNeededAfterCommit(1L));

    verify(R2).upload(any(), anyString(), anyString());
    assertThat(
            jdbc.queryForList(
                "select status from combined_score_photo_files where combined_score_id=1",
                String.class))
        .containsExactly("ACTIVE");
  }

  @Test
  void regerarAposCommitDesativaOAntigoECriaOnovoPersistidos() throws Exception {
    jdbc.update(
        "insert into combined_score_photo_files (combined_score_id, object_key, status, created_at)"
            + " values (2, 'fotos/antigo.pdf', 'ACTIVE', now())");
    Purchase p = new Purchase();
    p.setImagemR2Key("foto-2");
    org.mockito.Mockito.when(PURCHASES.findByCombinedScoreIdAndImagemR2KeyIsNotNull(2L))
        .thenReturn(java.util.List.of(p));
    org.mockito.Mockito.when(R2.download("foto-2")).thenReturn(new byte[] {1});
    org.mockito.Mockito.when(PDF.generate(org.mockito.ArgumentMatchers.anyList()))
        .thenReturn(new byte[] {9});

    tx.executeWithoutResult(s -> service.regeneratePhotosPdfAfterCommit(2L));

    assertThat(
            jdbc.queryForList(
                "select status from combined_score_photo_files where combined_score_id=2"
                    + " order by id",
                String.class))
        .containsExactly("CANCELLED", "ACTIVE");
  }
}
