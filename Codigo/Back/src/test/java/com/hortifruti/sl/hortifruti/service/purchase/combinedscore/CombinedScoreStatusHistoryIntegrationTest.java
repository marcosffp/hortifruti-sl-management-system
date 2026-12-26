package com.hortifruti.sl.hortifruti.service.purchase.combinedscore;

import static org.assertj.core.api.Assertions.assertThat;

import com.hortifruti.sl.hortifruti.model.purchase.CombinedScore;
import com.hortifruti.sl.hortifruti.model.purchase.CombinedScoreStatusHistory;
import com.hortifruti.sl.hortifruti.model.purchase.Status;
import com.hortifruti.sl.hortifruti.repository.purchase.CombinedScoreRepository;
import com.hortifruti.sl.hortifruti.repository.purchase.CombinedScoreStatusHistoryRepository;
import jakarta.persistence.EntityManagerFactory;
import java.math.BigDecimal;
import java.util.List;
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
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Prova, com Spring Data + Hibernate + MySQL reais, que salvar um agrupamento depois de um método
 * de domínio grava o histórico de status (save e saveAndFlush). Só roda com {@code
 * -Dschema.validate.url=...} apontando para um banco migrado (ver {@code SchemaValidationTest}).
 */
@EnabledIfSystemProperty(named = "schema.validate.url", matches = ".+")
class CombinedScoreStatusHistoryIntegrationTest {

  @Configuration
  @EnableTransactionManagement
  @EnableJpaRepositories(basePackages = "com.hortifruti.sl.hortifruti.repository.purchase")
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
    JdbcTemplate jdbcTemplate(DataSource dataSource) {
      return new JdbcTemplate(dataSource);
    }

    @Bean
    CombinedScoreStatusHistoryRecorder recorder(CombinedScoreStatusHistoryRepository repository) {
      return new CombinedScoreStatusHistoryRecorder(repository);
    }
  }

  @Test
  void salvarAposMetodoDeDominioGravaHistorico() {
    try (AnnotationConfigApplicationContext ctx =
        new AnnotationConfigApplicationContext(Config.class)) {
      JdbcTemplate jdbc = ctx.getBean(JdbcTemplate.class);
      CombinedScoreRepository scores = ctx.getBean(CombinedScoreRepository.class);
      CombinedScoreStatusHistoryRepository history =
          ctx.getBean(CombinedScoreStatusHistoryRepository.class);
      TransactionTemplate tx =
          new TransactionTemplate(ctx.getBean(PlatformTransactionManager.class));

      jdbc.update(
          "INSERT IGNORE INTO clients (id, client_name, address, document, variable_price,"
              + " only_billet, requires_purchase_proof, ativo, created_at, updated_at)"
              + " VALUES (9001, 'T', 'a', '1', 0, 0, 0, 1, NOW(), NOW())");

      // Criação via saveAndFlush (caminho de createCombinedScore) e depois pagamento via save.
      Long id =
          tx.execute(
              status -> {
                CombinedScore score =
                    CombinedScore.builder().clientId(9001L).totalValue(BigDecimal.TEN).build();
                score.abrir();
                return scores.saveAndFlush(score).getId();
              });
      tx.executeWithoutResult(
          status -> {
            CombinedScore score = scores.findById(id).orElseThrow();
            score.confirmarPagamento();
            scores.save(score);
          });

      List<CombinedScoreStatusHistory> rows = history.findByCombinedScoreIdOrderByIdAsc(id);
      assertThat(rows).hasSize(2);
      assertThat(rows.get(0).getFromStatus()).isNull();
      assertThat(rows.get(0).getToStatus()).isEqualTo(Status.PENDENTE);
      assertThat(rows.get(1).getFromStatus()).isEqualTo(Status.PENDENTE);
      assertThat(rows.get(1).getToStatus()).isEqualTo(Status.PAGO);
      assertThat(rows.get(1).getChangedBy()).isEqualTo("sistema");
      assertThat(rows.get(1).getReason()).isEqualTo("Pagamento confirmado");

      jdbc.update("DELETE FROM combined_score_status_history WHERE combined_score_id = ?", id);
      jdbc.update("DELETE FROM combined_scores WHERE id = ?", id);
      jdbc.update("DELETE FROM clients WHERE id = 9001");
    }
  }
}
