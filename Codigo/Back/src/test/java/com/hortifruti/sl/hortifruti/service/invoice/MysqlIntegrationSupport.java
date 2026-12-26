package com.hortifruti.sl.hortifruti.service.invoice;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.hortifruti.sl.hortifruti.dto.invoice.AddressRequest;
import com.hortifruti.sl.hortifruti.dto.invoice.RecipientRequest;
import com.hortifruti.sl.hortifruti.integration.focus.FocusNfeApiClient;
import com.hortifruti.sl.hortifruti.model.purchase.Client;
import com.hortifruti.sl.hortifruti.model.purchase.CombinedScore;
import com.hortifruti.sl.hortifruti.repository.operation.ExternalOperationRepository;
import com.hortifruti.sl.hortifruti.repository.purchase.CombinedScoreRepository;
import com.hortifruti.sl.hortifruti.service.invoice.factory.InvoiceItem;
import com.hortifruti.sl.hortifruti.service.invoice.factory.InvoicePayload;
import com.hortifruti.sl.hortifruti.service.invoice.factory.Recipient;
import com.hortifruti.sl.hortifruti.service.operation.ExternalOperationService;
import com.hortifruti.sl.hortifruti.service.purchase.client.ClientService;
import com.hortifruti.sl.hortifruti.service.purchase.combinedscore.CombinedScoreService;
import com.hortifruti.sl.hortifruti.support.BancoMysql;
import jakarta.persistence.EntityManagerFactory;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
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
import org.testcontainers.junit.jupiter.Testcontainers;

/**
 * Infra comum dos testes com MySQL 8.4 REAL (Testcontainers): contexto Spring, repositórios,
 * helpers.
 */
@Testcontainers(disabledWithoutDocker = true)
abstract class MysqlIntegrationSupport {

  static BancoMysql mysql = BancoMysql.novo();

  @Configuration
  @EnableTransactionManagement
  @EnableJpaRepositories(basePackages = {"com.hortifruti.sl.hortifruti.repository"})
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
      return emf(dataSource, "create", "com.hortifruti.sl.hortifruti.model");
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
    JdbcTemplate jdbcTemplate(DataSource dataSource) {
      return new JdbcTemplate(dataSource);
    }

    @Bean
    com.hortifruti.sl.hortifruti.service.user.RefreshTokenService refreshTokenService(
        com.hortifruti.sl.hortifruti.repository.user.RefreshTokenRepository tokens,
        com.hortifruti.sl.hortifruti.repository.UserRepository users) {
      var s =
          new com.hortifruti.sl.hortifruti.service.user.RefreshTokenService(
              tokens, users, new com.hortifruti.sl.hortifruti.config.auth.TokenHasher());
      org.springframework.test.util.ReflectionTestUtils.setField(s, "diasExpiracao", 30L);
      return s;
    }

    @Bean
    ExternalOperationService externalOperationService(ExternalOperationRepository repository) {
      return new ExternalOperationService(repository);
    }
  }

  static LocalContainerEntityManagerFactoryBean emf(
      DataSource dataSource, String ddl, String... packages) {
    LocalContainerEntityManagerFactoryBean f = new LocalContainerEntityManagerFactoryBean();
    f.setDataSource(dataSource);
    f.setPackagesToScan(packages);
    f.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
    f.setJpaPropertyMap(
        Map.of(
            "hibernate.hbm2ddl.auto",
            ddl,
            "hibernate.physical_naming_strategy",
            "org.hibernate.boot.model.naming.CamelCaseToUnderscoresNamingStrategy",
            "hibernate.implicit_naming_strategy",
            "org.springframework.boot.hibernate.SpringImplicitNamingStrategy"));
    return f;
  }

  static AnnotationConfigApplicationContext ctx;

  CombinedScoreRepository scores;
  ExternalOperationRepository operationsRepository;
  ExternalOperationService operations;
  TransactionTemplate tx;

  @BeforeAll
  static void sobeContexto() {
    mysql = BancoMysql.novo(); // banco novo e vazio para cada classe concreta
    ctx = new AnnotationConfigApplicationContext(Config.class);
  }

  @AfterAll
  static void fechaContexto() {
    if (ctx != null) {
      ctx.close();
    }
  }

  @BeforeEach
  void limpa() {
    scores = ctx.getBean(CombinedScoreRepository.class);
    operationsRepository = ctx.getBean(ExternalOperationRepository.class);
    operations = ctx.getBean(ExternalOperationService.class);
    tx = ctx.getBean(TransactionTemplate.class);
    JdbcTemplate jdbc = ctx.getBean(JdbcTemplate.class);
    jdbc.execute("DELETE FROM external_operation");
    jdbc.execute("DELETE FROM refresh_tokens");
    jdbc.execute("DELETE FROM combined_score_status_history");
    jdbc.execute("DELETE FROM combined_scores");
  }

  Long novoAgrupamento() {
    return tx.execute(
        s -> {
          CombinedScore cs =
              CombinedScore.builder()
                  .clientId(10L)
                  .totalValue(BigDecimal.TEN)
                  .confirmedAt(LocalDate.of(2026, 3, 2))
                  .dueDate(LocalDate.of(2026, 3, 17))
                  .groupedProducts(new ArrayList<>())
                  .build();
          cs.abrir();
          return scores.save(cs).getId();
        });
  }

  /** Contexto de emissão com Focus e demais colaboradores mockados, mas banco/lock/tx REAIS. */
  record Emissao(
      IssueInvoice issueInvoice,
      FocusNfeApiClient focus,
      CombinedScoreService combinedScoreService,
      FiscalNoteXmlStorageService xml) {}

  Emissao novaEmissao() {
    ClientService clientService = mock(ClientService.class);
    Recipient recipient = mock(Recipient.class);
    InvoiceItem invoiceItem = mock(InvoiceItem.class);
    InvoicePayload payload = mock(InvoicePayload.class);
    FiscalNoteXmlStorageService xml = mock(FiscalNoteXmlStorageService.class);
    FocusNfeApiClient focus = mock(FocusNfeApiClient.class);
    CombinedScoreService css = mock(CombinedScoreService.class);

    when(clientService.findById(10L))
        .thenReturn(Client.builder().id(10L).clientName("ACME").build());
    when(recipient.createRecipientRequest(10L))
        .thenReturn(
            new RecipientRequest(
                "1",
                null,
                "ACME",
                null,
                null,
                null,
                new AddressRequest("R", "1", null, "B", "BH", "MG", "3", null, null, null),
                null,
                1));
    when(invoiceItem.createItems(any(), eq("MG"))).thenReturn(List.of());
    when(payload.buildFocusNfePayload(any(), anyString())).thenReturn("{}");
    // lock e persistência REAIS: o mock só delega ao repositório (que roda na transação do
    // chamador)
    when(css.findByIdForUpdate(anyLong()))
        .thenAnswer(inv -> scores.findByIdForUpdate(inv.getArgument(0)).orElseThrow());
    when(css.save(any())).thenAnswer(inv -> scores.save(inv.getArgument(0)));

    IssueInvoice issueInvoice =
        new IssueInvoice(
            clientService, css, recipient, invoiceItem, payload, focus, xml, operations, tx);
    return new Emissao(issueInvoice, focus, css, xml);
  }

  static final String RESPOSTA_OK =
      "{\"ref\":\"ref-focus\",\"status\":\"processando_autorizacao\"}";
}
