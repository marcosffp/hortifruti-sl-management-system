package com.hortifruti.sl.hortifruti.service.invoice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hortifruti.sl.hortifruti.exception.invoice.InvoiceException;
import com.hortifruti.sl.hortifruti.model.operation.ExternalOperation;
import com.hortifruti.sl.hortifruti.model.operation.ExternalOperationStatus;
import com.hortifruti.sl.hortifruti.model.operation.ExternalOperationType;
import com.hortifruti.sl.hortifruti.model.purchase.CombinedScore;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import javax.sql.DataSource;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.jdbc.DataSourceBuilder;
import org.springframework.core.io.ClassPathResource;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;

/**
 * Prova, com MySQL 8.4 REAL (Testcontainers) e transações/locks reais do Hibernate, o que os mocks
 * da Etapa 0 não conseguiam provar:
 *
 * <ul>
 *   <li>Concorrência: N requisições simultâneas de emissão de NF-e para o mesmo agrupamento geram
 *       exatamente UM POST à Focus NFe e UMA nota registrada (lock FOR UPDATE + operação aberta).
 *   <li>O lock da linha NÃO é retido durante a chamada HTTP (T1 comitada antes do POST).
 *   <li>Rollback real de T2 deixa a operação {@code EXTERNAL_CONFIRMED} e a conciliação conclui.
 *   <li>Concorrência otimista ({@code @Version}) em {@code ExternalOperation}.
 *   <li>A migration V38 é compatível com a entidade (o {@code ddl-auto=validate} de produção).
 * </ul>
 *
 * Ignorado automaticamente quando não há Docker. A Focus NFe é sempre mock: nenhuma chamada real.
 */
class ExternalOperationMysqlIntegrationTest extends MysqlIntegrationSupport {

  @Test
  @DisplayName(
      "CONCORRÊNCIA REAL: 8 requisições simultâneas => 1 POST à Focus, 1 NF registrada, 1 operação SUCCEEDED")
  void oitoRequisicoesSimultaneasEmitemUmaUnicaNota() throws Exception {
    Long id = novoAgrupamento();
    Emissao e = novaEmissao();
    AtomicInteger posts = new AtomicInteger();
    when(e.focus().sendRequest(anyString(), anyString()))
        .thenAnswer(
            inv -> {
              posts.incrementAndGet();
              Thread.sleep(400); // alarga a janela em que as outras requisições chegam
              return RESPOSTA_OK;
            });

    int n = 8;
    ExecutorService pool = Executors.newFixedThreadPool(n);
    CyclicBarrier largada = new CyclicBarrier(n);
    List<Future<Object>> futuros = new ArrayList<>();
    for (int i = 0; i < n; i++) {
      futuros.add(
          pool.submit(
              (Callable<Object>)
                  () -> {
                    largada.await();
                    try {
                      return e.issueInvoice().issueInvoice(id, "");
                    } catch (Exception ex) {
                      return ex;
                    }
                  }));
    }
    List<Object> resultados = new ArrayList<>();
    for (Future<Object> f : futuros) {
      resultados.add(f.get(60, TimeUnit.SECONDS));
    }
    pool.shutdown();

    long sucessos = resultados.stream().filter(r -> !(r instanceof Exception)).count();
    List<Exception> recusas =
        resultados.stream().filter(r -> r instanceof Exception).map(r -> (Exception) r).toList();

    assertThat(posts.get()).as("POSTs à Focus NFe").isEqualTo(1);
    assertThat(sucessos).isEqualTo(1);
    assertThat(recusas)
        .hasSize(n - 1)
        .allSatisfy(
            ex -> {
              assertThat(ex).isInstanceOf(InvoiceException.class);
              assertThat(ex.getMessage()).containsAnyOf("já foi emitida", "em andamento");
            });

    CombinedScore depois = scores.findById(id).orElseThrow();
    assertThat(depois.isHasInvoice()).isTrue();
    assertThat(depois.getInvoiceRef()).isEqualTo("ref-focus");
    List<ExternalOperation> ops = operationsRepository.findAll();
    assertThat(ops).hasSize(1);
    assertThat(ops.get(0).getOperationType()).isEqualTo(ExternalOperationType.NFE_ISSUE);
    assertThat(ops.get(0).getStatus()).isEqualTo(ExternalOperationStatus.SUCCEEDED);
  }

  @Test
  @DisplayName(
      "LOCK REAL: durante o POST à Focus a linha do agrupamento está LIVRE (T1 já comitou)")
  void linhaNaoEstaTravadaDuranteOHttp() throws Exception {
    Long id = novoAgrupamento();
    Emissao e = novaEmissao();
    AtomicInteger conseguiuTravarDuranteHttp = new AtomicInteger(-1);
    when(e.focus().sendRequest(anyString(), anyString()))
        .thenAnswer(
            inv -> {
              // outra thread, outra transação: tenta SELECT ... FOR UPDATE na mesma linha
              ExecutorService outra = Executors.newSingleThreadExecutor();
              try {
                Future<Boolean> f =
                    outra.submit(
                        () ->
                            tx.execute(
                                s -> {
                                  ctx.getBean(JdbcTemplate.class)
                                      .execute("SET SESSION innodb_lock_wait_timeout = 2");
                                  return scores.findByIdForUpdate(id).isPresent();
                                }));
                conseguiuTravarDuranteHttp.set(f.get(10, TimeUnit.SECONDS) ? 1 : 0);
              } catch (Exception ex) {
                conseguiuTravarDuranteHttp.set(0); // timeout de lock => linha estava retida
              } finally {
                outra.shutdownNow();
              }
              return RESPOSTA_OK;
            });

    e.issueInvoice().issueInvoice(id, "");

    assertThat(conseguiuTravarDuranteHttp.get())
        .as("outra transação conseguiu o FOR UPDATE durante o HTTP")
        .isEqualTo(1);
  }

  @Test
  @DisplayName(
      "ROLLBACK REAL de T2: NF fica fora do agrupamento, operação EXTERNAL_CONFIRMED; reemissão bloqueada; conciliação conclui")
  void falhaEmT2DeixaOperacaoRecuperavelEAConciliacaoConclui() throws Exception {
    Long id = novoAgrupamento();
    Emissao e = novaEmissao();
    when(e.focus().sendRequest(anyString(), anyString())).thenReturn(RESPOSTA_OK);
    // T2 falha ao salvar (o registrarNota já aconteceu em memória: o rollback real tem de
    // descartá-lo)
    org.mockito.Mockito.doThrow(new IllegalStateException("db caiu em T2"))
        .doAnswer(inv -> scores.save(inv.getArgument(0)))
        .when(e.combinedScoreService())
        .save(any());

    assertThatThrownBy(() -> e.issueInvoice().issueInvoice(id, ""))
        .isInstanceOf(InvoiceException.class)
        .hasMessageContaining("FOI emitida");

    assertThat(scores.findById(id).orElseThrow().isHasInvoice()).isFalse(); // rollback real
    ExternalOperation op = operationsRepository.findAll().get(0);
    assertThat(op.getStatus()).isEqualTo(ExternalOperationStatus.EXTERNAL_CONFIRMED);

    // reemissão enquanto a conciliação não conclui: bloqueada, sem novo POST
    assertThatThrownBy(() -> e.issueInvoice().issueInvoice(id, ""))
        .isInstanceOf(InvoiceException.class)
        .hasMessageContaining("em andamento");
    org.mockito.Mockito.verify(e.focus(), org.mockito.Mockito.times(1))
        .sendRequest(anyString(), anyString());

    // conciliação (job): consulta a Focus pela ref e conclui o registro local
    FiscalNoteFocusNfeClient focusClient = mock(FiscalNoteFocusNfeClient.class);
    when(focusClient.fetchStatus(op.getExternalRef()))
        .thenReturn(new ObjectMapper().readTree("{\"status\":\"autorizado\"}"));
    new InvoiceOperationReconcilers.IssueReconciler(
            focusClient, e.issueInvoice(), operations, e.xml())
        .reconcile(op);

    CombinedScore depois = scores.findById(id).orElseThrow();
    assertThat(depois.isHasInvoice()).isTrue();
    // a conciliação só conhece a ref que NÓS enviamos (a Focus a devolve igual; ver H-09)
    assertThat(depois.getInvoiceRef()).isEqualTo(op.getExternalRef());
    assertThat(operationsRepository.findById(op.getId()).orElseThrow().getStatus())
        .isEqualTo(ExternalOperationStatus.SUCCEEDED);
  }

  @Test
  @DisplayName(
      "Operação UNKNOWN (timeout sem confirmação) bloqueia nova emissão no banco real; FAILED libera")
  void operacaoUnknownBloqueiaEFailedLibera() {
    Long id = novoAgrupamento();
    Emissao e = novaEmissao();
    when(e.focus().sendRequest(anyString(), anyString()))
        .thenThrow(new InvoiceException("timeout"));
    when(e.focus().sendGetRequest(anyString(), anyInt())).thenThrow(new InvoiceException("fora"));

    assertThatThrownBy(() -> e.issueInvoice().issueInvoice(id, ""))
        .isInstanceOf(InvoiceException.class);
    ExternalOperation op = operationsRepository.findAll().get(0);
    assertThat(op.getStatus()).isEqualTo(ExternalOperationStatus.UNKNOWN);

    assertThatThrownBy(() -> e.issueInvoice().issueInvoice(id, ""))
        .hasMessageContaining("em andamento");

    // a conciliação decide que a Focus não conhece a ref => libera
    operations.markFailed(op.getId(), "conciliação: inexistente");
    org.mockito.Mockito.doReturn(RESPOSTA_OK).when(e.focus()).sendRequest(anyString(), anyString());
    e.issueInvoice().issueInvoice(id, "");
    assertThat(scores.findById(id).orElseThrow().isHasInvoice()).isTrue();
  }

  @Test
  @DisplayName(
      "GESTÃO (MySQL real): gerente encerra UNKNOWN manualmente => auditoria gravada e reemissão liberada; EXTERNAL_CONFIRMED é recusada")
  void encerramentoManualLiberaReemissaoComAuditoria() {
    Long id = novoAgrupamento();
    Emissao e = novaEmissao();
    when(e.focus().sendRequest(anyString(), anyString()))
        .thenThrow(new InvoiceException("timeout"));
    when(e.focus().sendGetRequest(anyString(), anyInt())).thenThrow(new InvoiceException("fora"));
    assertThatThrownBy(() -> e.issueInvoice().issueInvoice(id, ""))
        .isInstanceOf(InvoiceException.class);
    ExternalOperation op = operationsRepository.findAll().get(0);
    assertThat(op.getStatus()).isEqualTo(ExternalOperationStatus.UNKNOWN);

    var admin =
        new com.hortifruti.sl.hortifruti.service.operation.ExternalOperationAdminService(
            operationsRepository, operations, List.of());
    var pendentes =
        admin.list(null, null, id, true, org.springframework.data.domain.PageRequest.of(0, 10));
    assertThat(pendentes.getContent()).hasSize(1);
    assertThat(admin.summary().get(ExternalOperationStatus.UNKNOWN)).isEqualTo(1L);

    admin.resolveAsNotExecuted(op.getId(), "gerente@x", "Confirmei na Focus: ref inexistente");

    ExternalOperation depois = operationsRepository.findById(op.getId()).orElseThrow();
    assertThat(depois.getStatus()).isEqualTo(ExternalOperationStatus.FAILED);
    assertThat(depois.getResolvedBy()).isEqualTo("gerente@x");
    assertThat(
            admin
                .list(null, null, id, true, org.springframework.data.domain.PageRequest.of(0, 10))
                .getContent())
        .isEmpty();
    org.mockito.Mockito.doReturn(RESPOSTA_OK).when(e.focus()).sendRequest(anyString(), anyString());
    e.issueInvoice().issueInvoice(id, "");
    assertThat(scores.findById(id).orElseThrow().isHasInvoice()).isTrue();
  }

  @Test
  @DisplayName(
      "@Version: duas conclusões concorrentes da mesma operação — a segunda falha em vez de sobrescrever")
  void concorrenciaOtimistaNaOperacao() {
    Long id = novoAgrupamento();
    Long opId =
        tx.execute(s -> operations.begin(ExternalOperationType.NFE_ISSUE, id, "r1").getId());

    ExternalOperation a = operationsRepository.findById(opId).orElseThrow();
    ExternalOperation b = operationsRepository.findById(opId).orElseThrow();
    a.markSucceeded();
    operationsRepository.save(a);
    b.markUnknown("tardia");

    assertThatThrownBy(() -> operationsRepository.save(b))
        .isInstanceOf(OptimisticLockingFailureException.class);
    assertThat(operationsRepository.findById(opId).orElseThrow().getStatus())
        .isEqualTo(ExternalOperationStatus.SUCCEEDED);
  }

  @Test
  @DisplayName("Migration V38 é compatível com a entidade (hibernate validate, como em produção)")
  void migrationV38CompativelComEntidade() throws Exception {
    try (Connection root =
            DriverManager.getConnection(mysql.getJdbcUrl(), "root", mysql.getRootPassword());
        Statement st = root.createStatement()) {
      st.execute("CREATE DATABASE IF NOT EXISTS migration_check");
    }
    String url = mysql.getJdbcUrl().replaceFirst("/[^/?]+(\\?|$)", "/migration_check$1");
    try (Connection c = DriverManager.getConnection(url, "root", mysql.getRootPassword())) {
      ScriptUtils.executeSqlScript(
          c, new ClassPathResource("db/migration/V38__create_external_operation.sql"));
      // idempotente: rodar de novo não pode quebrar
      ScriptUtils.executeSqlScript(
          c, new ClassPathResource("db/migration/V38__create_external_operation.sql"));
      // o pacote `model.operation` também mapeia as tabelas da V39 (idempotência por operação)
      ScriptUtils.executeSqlScript(
          c, new ClassPathResource("db/migration/V39__create_idempotent_operation.sql"));
    }
    DataSource ds =
        DataSourceBuilder.create()
            .url(url)
            .username("root")
            .password(mysql.getRootPassword())
            .build();
    LocalContainerEntityManagerFactoryBean f =
        emf(ds, "validate", "com.hortifruti.sl.hortifruti.model.operation");
    f.afterPropertiesSet(); // lança se colunas/tipos divergirem
    assertThat(f.getObject()).isNotNull();
    f.destroy();
  }
}
