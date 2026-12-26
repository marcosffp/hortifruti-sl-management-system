package com.hortifruti.sl.hortifruti.service.dashboard;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.hortifruti.sl.hortifruti.dto.dashboard.DashboardResponse;
import com.hortifruti.sl.hortifruti.mapper.finance.TransactionMapper;
import com.hortifruti.sl.hortifruti.model.finance.Bank;
import com.hortifruti.sl.hortifruti.model.finance.Category;
import com.hortifruti.sl.hortifruti.model.finance.Statement;
import com.hortifruti.sl.hortifruti.model.finance.StatementOrigin;
import com.hortifruti.sl.hortifruti.model.finance.Transaction;
import com.hortifruti.sl.hortifruti.model.finance.TransactionType;
import com.hortifruti.sl.hortifruti.model.purchase.CombinedScore;
import com.hortifruti.sl.hortifruti.model.purchase.GroupedProduct;
import com.hortifruti.sl.hortifruti.repository.finance.TransactionRepository;
import com.hortifruti.sl.hortifruti.repository.purchase.CombinedScoreRepository;
import com.hortifruti.sl.hortifruti.service.finance.transaction.TransactionProcessingService;
import com.hortifruti.sl.hortifruti.service.purchase.combinedscore.CombinedScoreService;
import com.hortifruti.sl.hortifruti.support.BancoMysql;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.Month;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import javax.sql.DataSource;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.boot.jdbc.DataSourceBuilder;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.SharedEntityManagerCreator;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Testcontainers;

/**
 * Etapa 3 (performance): o número de consultas SQL do dashboard NÃO pode crescer com a quantidade
 * de agrupamentos do período. Antes da otimização, cada {@code CombinedScore} confirmado disparava
 * um {@code SELECT} extra para carregar {@code groupedProducts} (N+1). MySQL 8.4 real, com a
 * contagem de {@code PreparedStatement}s do próprio Hibernate ({@link Statistics}).
 */
@Testcontainers(disabledWithoutDocker = true)
class DashboardQueryCountMysqlIntegrationTest {

  static final BancoMysql mysql = BancoMysql.novo();

  @Configuration
  @EnableTransactionManagement
  @EnableJpaRepositories(
      basePackages = {
        "com.hortifruti.sl.hortifruti.repository.purchase",
        "com.hortifruti.sl.hortifruti.repository.finance"
      })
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
    LocalContainerEntityManagerFactoryBean entityManagerFactory(DataSource dataSource) {
      LocalContainerEntityManagerFactoryBean f = new LocalContainerEntityManagerFactoryBean();
      f.setDataSource(dataSource);
      f.setPackagesToScan("com.hortifruti.sl.hortifruti.model");
      f.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
      f.setJpaPropertyMap(
          Map.of(
              "hibernate.hbm2ddl.auto",
              "create",
              "hibernate.generate_statistics",
              "true",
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
    TransactionProcessingService transactionProcessingService(TransactionRepository repository) {
      return new TransactionProcessingService(repository, mock(TransactionMapper.class));
    }

    @Bean
    CombinedScoreService combinedScoreService(CombinedScoreRepository repository) {
      CombinedScoreService service = mock(CombinedScoreService.class);
      when(service.findAllConfirmedBetween(any(), any()))
          .thenAnswer(
              inv -> repository.findByConfirmedAtBetween(inv.getArgument(0), inv.getArgument(1)));
      return service;
    }

    @Bean
    DashboardService dashboardService(
        TransactionProcessingService transactions, CombinedScoreService scores) {
      return new DashboardService(transactions, scores);
    }
  }

  static AnnotationConfigApplicationContext ctx;

  @BeforeAll
  static void sobeContexto() {
    ctx = new AnnotationConfigApplicationContext(Config.class);
  }

  @AfterAll
  static void fechaContexto() {
    if (ctx != null) {
      ctx.close();
    }
  }

  private void semear(int agrupamentos, int produtosPorAgrupamento) {
    TransactionTemplate tx = ctx.getBean(TransactionTemplate.class);
    JdbcTemplate jdbc = new JdbcTemplate(ctx.getBean(DataSource.class));
    jdbc.execute("DELETE FROM grouped_product");
    jdbc.execute("DELETE FROM combined_score_status_history");
    jdbc.execute("DELETE FROM combined_scores");
    jdbc.execute("DELETE FROM transactions");
    jdbc.execute("DELETE FROM statements");

    CombinedScoreRepository scores = ctx.getBean(CombinedScoreRepository.class);
    TransactionRepository transactions = ctx.getBean(TransactionRepository.class);
    EntityManager em =
        SharedEntityManagerCreator.createSharedEntityManager(
            ctx.getBean(EntityManagerFactory.class));
    tx.executeWithoutResult(
        s -> {
          Statement extrato =
              Statement.builder()
                  .name("extrato-teste")
                  .bank(Bank.SICOOB)
                  .origin(StatementOrigin.PDF_UPLOAD)
                  .build();
          em.persist(extrato);
          List<Transaction> lote = new ArrayList<>();
          for (int i = 0; i < 20; i++) {
            lote.add(
                Transaction.builder()
                    .statement(extrato)
                    .transactionDate(LocalDate.of(2026, 3, 1 + (i % 25)))
                    .history("h" + i)
                    .amount(BigDecimal.valueOf(100 + i))
                    .category(i % 2 == 0 ? Category.VENDAS_PIX : Category.FORNECEDOR)
                    .transactionType(i % 2 == 0 ? TransactionType.CREDITO : TransactionType.DEBITO)
                    .hash("hash-" + i)
                    .build());
          }
          transactions.saveAll(lote);
          for (int i = 0; i < agrupamentos; i++) {
            CombinedScore cs =
                CombinedScore.builder()
                    .clientId(10L + i)
                    .totalValue(BigDecimal.TEN)
                    .confirmedAt(LocalDate.of(2026, 3, 1 + (i % 25)))
                    .dueDate(LocalDate.of(2026, 3, 28))
                    .groupedProducts(new ArrayList<>())
                    .build();
            cs.abrir();
            for (int p = 0; p < produtosPorAgrupamento; p++) {
              cs.getGroupedProducts()
                  .add(
                      GroupedProduct.builder()
                          .code("P" + p)
                          .name("Produto " + p)
                          .price(BigDecimal.ONE)
                          .quantity(BigDecimal.valueOf(p + 1))
                          .totalValue(BigDecimal.valueOf(p + 1))
                          .combinedScore(cs)
                          .build());
            }
            scores.save(cs);
          }
        });
  }

  private long consultasDoDashboard(int agrupamentos) {
    Statistics stats =
        ctx.getBean(EntityManagerFactory.class).unwrap(SessionFactory.class).getStatistics();
    stats.clear();
    DashboardResponse resposta =
        ctx.getBean(DashboardService.class)
            .getDashboardData(
                LocalDate.of(2026, 3, 1), LocalDate.of(2026, 3, 31), Month.MARCH, 2026);
    // O JOIN do @EntityGraph NÃO pode duplicar agrupamentos: cada um vale 10 e cada um tem 1
    // unidade a
    // mais de P3 (quantidade 4) — duplicar inflaria os totais.
    assertThat(resposta.fluxoDeVendas().values().stream().reduce(BigDecimal.ZERO, BigDecimal::add))
        .isEqualByComparingTo(BigDecimal.TEN.multiply(BigDecimal.valueOf(agrupamentos)));
    assertThat(resposta.produtosEmAlta()).isNotEmpty();
    assertThat(resposta.produtosEmAlta().get(0).quantidadeTotal())
        .isEqualByComparingTo(BigDecimal.valueOf(4L * agrupamentos));
    return stats.getPrepareStatementCount();
  }

  @Test
  void consultasDoDashboardNaoCrescemComOVolumeDeAgrupamentos() {
    semear(5, 4);
    long poucos = consultasDoDashboard(5);
    semear(60, 4);
    long muitos = consultasDoDashboard(60);

    System.out.println(
        "PERF dashboard: 5 agrupamentos => " + poucos + " consultas; 60 => " + muitos);
    assertThat(muitos).as("consultas com 60 agrupamentos vs 5").isEqualTo(poucos);
  }
}
