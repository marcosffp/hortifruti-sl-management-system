package com.hortifruti.sl.hortifruti.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.hortifruti.sl.hortifruti.dto.billet.BilletRequestSimplified;
import com.hortifruti.sl.hortifruti.dto.billet.Pagador;
import com.hortifruti.sl.hortifruti.dto.invoice.AddressRequest;
import com.hortifruti.sl.hortifruti.dto.invoice.RecipientRequest;
import com.hortifruti.sl.hortifruti.exception.invoice.InvoiceException;
import com.hortifruti.sl.hortifruti.exception.storage.StorageException;
import com.hortifruti.sl.hortifruti.integration.focus.FocusNfeApiClient;
import com.hortifruti.sl.hortifruti.integration.sicoob.SicoobEnvironmentGuard;
import com.hortifruti.sl.hortifruti.model.operation.ExternalOperation;
import com.hortifruti.sl.hortifruti.model.operation.ExternalOperationType;
import com.hortifruti.sl.hortifruti.model.purchase.Client;
import com.hortifruti.sl.hortifruti.model.purchase.CombinedScore;
import com.hortifruti.sl.hortifruti.repository.billet.BilletFileRepository;
import com.hortifruti.sl.hortifruti.service.billet.BilletCancel;
import com.hortifruti.sl.hortifruti.service.billet.BilletFactory;
import com.hortifruti.sl.hortifruti.service.billet.BilletFileStorageService;
import com.hortifruti.sl.hortifruti.service.billet.BilletInfoCombinedAndClient;
import com.hortifruti.sl.hortifruti.service.billet.BilletIssue;
import com.hortifruti.sl.hortifruti.service.billet.BilletQuery;
import com.hortifruti.sl.hortifruti.service.billet.BilletService;
import com.hortifruti.sl.hortifruti.service.billet.SicoobOpenBilletReconciler;
import com.hortifruti.sl.hortifruti.service.invoice.DanfeXmlService;
import com.hortifruti.sl.hortifruti.service.invoice.FiscalNoteXmlStorageService;
import com.hortifruti.sl.hortifruti.service.invoice.InvoiceCancelService;
import com.hortifruti.sl.hortifruti.service.invoice.InvoiceQuery;
import com.hortifruti.sl.hortifruti.service.invoice.InvoiceService;
import com.hortifruti.sl.hortifruti.service.invoice.IssueInvoice;
import com.hortifruti.sl.hortifruti.service.invoice.factory.InvoiceItem;
import com.hortifruti.sl.hortifruti.service.invoice.factory.InvoicePayload;
import com.hortifruti.sl.hortifruti.service.invoice.factory.Recipient;
import com.hortifruti.sl.hortifruti.service.operation.ExternalOperationService;
import com.hortifruti.sl.hortifruti.service.purchase.client.ClientService;
import com.hortifruti.sl.hortifruti.service.purchase.combinedscore.CombinedScoreService;
import com.hortifruti.sl.hortifruti.service.storage.R2StorageService;
import com.hortifruti.sl.hortifruti.support.RecordingTransactionManager;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * FRONTEIRAS TRANSACIONAIS reais de {@link IssueInvoice}, {@link InvoiceService} e {@link
 * BilletService} (Etapa 1 — este arquivo era o teste de caracterização da Etapa 0 e foi INVERTIDO
 * de propósito: os mesmos cenários que provavam "HTTP com transação ativa" agora provam o
 * contrário).
 *
 * <p>Sobe um contexto Spring mínimo com proxies {@code @Transactional} REAIS e um {@link
 * RecordingTransactionManager} (sem banco, sem rede). Afirma que:
 *
 * <ol>
 *   <li>ARQ-01: a chamada HTTP externa acontece SEM transação ativa, entre T1 e T2.
 *   <li>AUD-002: falha do R2 não desfaz mais o registro do boleto (R2 roda após o commit de T2).
 * </ol>
 *
 * <p>Limite: o {@code RecordingTransactionManager} reproduz propagação e rollback-only, mas não é
 * um banco — locks e concorrência reais são provados em {@code ExternalOperationConcurrencyIT}.
 */
class TransactionBoundaryCharacterizationTest {

  @Configuration
  @EnableTransactionManagement(proxyTargetClass = true)
  static class TxConfig {
    @Bean
    RecordingTransactionManager transactionManager() {
      return new RecordingTransactionManager();
    }
  }

  private AnnotationConfigApplicationContext ctx;

  @AfterEach
  void fecha() {
    if (ctx != null) {
      ctx.close();
    }
  }

  private AnnotationConfigApplicationContext novoContexto() {
    AnnotationConfigApplicationContext c = new AnnotationConfigApplicationContext();
    c.register(TxConfig.class);
    return c;
  }

  /** ExternalOperationService falso: begin() devolve uma operação com id; nada vai a banco. */
  private ExternalOperationService operacoesMock;

  private ExternalOperationService operacoes() {
    if (operacoesMock == null) {
      operacoesMock = mock(ExternalOperationService.class);
      ExternalOperation op = ExternalOperation.start(ExternalOperationType.NFE_ISSUE, 1L, "ref");
      ReflectionTestUtils.setField(op, "id", 99L);
      when(operacoesMock.begin(any(), anyLong(), anyString())).thenReturn(op);
      when(operacoesMock.findOpen(anyLong(), any())).thenReturn(Optional.empty());
    }
    return operacoesMock;
  }

  private static CombinedScore agrupamento() {
    CombinedScore cs =
        CombinedScore.builder()
            .id(1L)
            .clientId(10L)
            .totalValue(BigDecimal.TEN)
            .confirmedAt(LocalDate.of(2026, 3, 2))
            .dueDate(LocalDate.of(2026, 3, 17))
            .groupedProducts(new ArrayList<>())
            .build();
    cs.abrir();
    return cs;
  }

  // =============================================================================================
  // NF-e
  // =============================================================================================

  private IssueInvoice contextoDeNfe(FocusNfeApiClient focus, CombinedScoreService css) {
    return contextoDeNfe(focus, css, false);
  }

  private IssueInvoice contextoDeNfe(
      FocusNfeApiClient focus, CombinedScoreService css, boolean comFachada) {
    ClientService clientService = mock(ClientService.class);
    Recipient recipient = mock(Recipient.class);
    InvoiceItem invoiceItem = mock(InvoiceItem.class);
    InvoicePayload payload = mock(InvoicePayload.class);
    FiscalNoteXmlStorageService xml = mock(FiscalNoteXmlStorageService.class);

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

    ctx = novoContexto();
    ctx.registerBean(
        IssueInvoice.class,
        () ->
            new IssueInvoice(
                clientService,
                css,
                recipient,
                invoiceItem,
                payload,
                focus,
                xml,
                operacoes(),
                new TransactionTemplate(ctx.getBean(RecordingTransactionManager.class))));
    if (comFachada) {
      ctx.registerBean(
          InvoiceService.class,
          () ->
              new InvoiceService(
                  ctx.getBean(IssueInvoice.class),
                  mock(InvoiceQuery.class),
                  mock(DanfeXmlService.class),
                  mock(InvoiceCancelService.class),
                  mock(FiscalNoteXmlStorageService.class),
                  css));
    }
    ctx.refresh();
    return ctx.getBean(IssueInvoice.class);
  }

  @Test
  @DisplayName("ARQ-01 CORRIGIDO: o POST à Focus NFe ocorre SEM transação, entre T1 e T2")
  void postDaFocusOcorreSemTransacaoAtiva() {
    AtomicBoolean transacaoAtivaDuranteHttp = new AtomicBoolean(true);
    AtomicReference<List<String>> eventosNoHttp = new AtomicReference<>();
    FocusNfeApiClient focus = mock(FocusNfeApiClient.class);
    when(focus.sendRequest(anyString(), anyString()))
        .thenAnswer(
            inv -> {
              transacaoAtivaDuranteHttp.set(
                  TransactionSynchronizationManager.isActualTransactionActive());
              eventosNoHttp.set(
                  List.copyOf(ctx.getBean(RecordingTransactionManager.class).events()));
              return "{\"ref\":\"r\",\"status\":\"processando_autorizacao\"}";
            });
    CombinedScoreService css = mock(CombinedScoreService.class);
    when(css.findByIdForUpdate(1L)).thenReturn(agrupamento());

    IssueInvoice issueInvoice = contextoDeNfe(focus, css);
    issueInvoice.issueInvoice(1L, "");

    assertThat(transacaoAtivaDuranteHttp).isFalse();
    // no instante do HTTP, T1 já tinha comitado (lock liberado)...
    assertThat(eventosNoHttp.get()).containsExactly("BEGIN", "COMMIT");
    // ...e T2 vem depois.
    assertThat(ctx.getBean(RecordingTransactionManager.class).events())
        .containsExactly("BEGIN", "COMMIT", "BEGIN", "COMMIT");
  }

  @Test
  @DisplayName(
      "ARQ-01 CORRIGIDO: a consulta de reconciliação após timeout também roda fora de transação")
  void reconciliacaoOcorreForaDaTransacao() {
    AtomicBoolean ativaNaReconciliacao = new AtomicBoolean(true);
    FocusNfeApiClient focus = mock(FocusNfeApiClient.class);
    when(focus.sendRequest(anyString(), anyString())).thenThrow(new InvoiceException("timeout"));
    when(focus.sendGetRequest(anyString(), anyInt()))
        .thenAnswer(
            inv -> {
              ativaNaReconciliacao.set(
                  TransactionSynchronizationManager.isActualTransactionActive());
              return "{\"ref\":\"r\",\"status\":\"autorizado\"}";
            });
    CombinedScoreService css = mock(CombinedScoreService.class);
    when(css.findByIdForUpdate(1L)).thenReturn(agrupamento());

    contextoDeNfe(focus, css).issueInvoice(1L, "");

    assertThat(ativaNaReconciliacao).isFalse();
  }

  @Test
  @DisplayName("InvoiceService (fachada) não abre transação própria em volta da emissão")
  void fachadaNaoAbreTransacao() {
    FocusNfeApiClient focus = mock(FocusNfeApiClient.class);
    when(focus.sendRequest(anyString(), anyString()))
        .thenReturn("{\"ref\":\"r\",\"status\":\"processando_autorizacao\"}");
    CombinedScoreService css = mock(CombinedScoreService.class);
    when(css.findByIdForUpdate(1L)).thenReturn(agrupamento());
    contextoDeNfe(focus, css, true);
    RecordingTransactionManager tm = ctx.getBean(RecordingTransactionManager.class);
    tm.clear();

    ctx.getBean(InvoiceService.class).issueInvoice(1L, "");

    // só T1 e T2 (abertas por IssueInvoice); a fachada não envolve nada
    assertThat(tm.events()).containsExactly("BEGIN", "COMMIT", "BEGIN", "COMMIT");
  }

  @Test
  @DisplayName(
      "Rejeição síncrona da Sefaz: T1 comitada (operação registrada), sem T2, operação FAILED")
  void rejeicaoNaoAbreT2() {
    FocusNfeApiClient focus = mock(FocusNfeApiClient.class);
    when(focus.sendRequest(anyString(), anyString()))
        .thenReturn("{\"ref\":\"r\",\"status\":\"erro_autorizacao\"}");
    CombinedScoreService css = mock(CombinedScoreService.class);
    CombinedScore cs = agrupamento();
    when(css.findByIdForUpdate(1L)).thenReturn(cs);

    IssueInvoice issueInvoice = contextoDeNfe(focus, css);
    assertThatThrownBy(() -> issueInvoice.issueInvoice(1L, ""))
        .isInstanceOf(InvoiceException.class);

    assertThat(ctx.getBean(RecordingTransactionManager.class).events())
        .containsExactly("BEGIN", "COMMIT");
    assertThat(cs.isHasInvoice()).isFalse();
    org.mockito.Mockito.verify(operacoesMock).markFailed(eq(99L), anyString());
  }

  // =============================================================================================
  // Boleto
  // =============================================================================================

  private record ContextoBoleto(
      BilletService service,
      BilletIssue billetIssue,
      CombinedScoreService combinedScoreService,
      R2StorageService r2) {}

  private ContextoBoleto contextoDeBoleto(CombinedScore cs) throws Exception {
    CombinedScoreService css = mock(CombinedScoreService.class);
    ClientService clientService = mock(ClientService.class);
    BilletFactory factory = mock(BilletFactory.class);
    BilletIssue issue = mock(BilletIssue.class);
    BilletQuery query = mock(BilletQuery.class);
    BilletCancel cancel = mock(BilletCancel.class);
    BilletInfoCombinedAndClient info = mock(BilletInfoCombinedAndClient.class);
    SicoobOpenBilletReconciler reconciler = mock(SicoobOpenBilletReconciler.class);
    SicoobEnvironmentGuard guard = mock(SicoobEnvironmentGuard.class);
    R2StorageService r2 = mock(R2StorageService.class);
    BilletFileRepository fileRepository = mock(BilletFileRepository.class);

    when(guard.isBlocked()).thenReturn(false);
    when(css.findByIdForUpdate(1L)).thenReturn(cs);
    when(info.findClientById(10L)).thenReturn(Client.builder().id(10L).clientName("ACME").build());
    Pagador pagador = new Pagador("1", "ACME", "R", "B", "BH", "3", "MG");
    when(factory.createPagadorFromClient(any())).thenReturn(pagador);
    when(factory.createBilletRequest(any(), anyLong(), any(), anyString()))
        .thenReturn(
            new BilletRequestSimplified(
                "2026-03-02", "SN-1", BigDecimal.TEN, "2026-03-17", pagador));

    ctx = novoContexto();
    ctx.registerBean(
        BilletFileStorageService.class,
        () -> {
          BilletFileStorageService s =
              new BilletFileStorageService(
                  r2, fileRepository, ctx.getBean(RecordingTransactionManager.class));
          ReflectionTestUtils.setField(s, "environment", "test");
          return s;
        });
    ctx.registerBean(
        BilletService.class,
        () ->
            new BilletService(
                css,
                clientService,
                factory,
                issue,
                query,
                cancel,
                info,
                ctx.getBean(BilletFileStorageService.class),
                reconciler,
                guard,
                operacoes(),
                new TransactionTemplate(ctx.getBean(RecordingTransactionManager.class))));
    ctx.refresh();
    return new ContextoBoleto(ctx.getBean(BilletService.class), issue, css, r2);
  }

  private static Map<String, Object> respostaSicoob() {
    Map<String, Object> corpo = new HashMap<>();
    corpo.put("pdf", new byte[] {1});
    corpo.put("nossoNumero", "NN-1");
    corpo.put("seuNumero", "SN-1");
    return corpo;
  }

  @Test
  @DisplayName("ARQ-01 CORRIGIDO: o POST ao Sicoob ocorre SEM transação, entre T1 e T2")
  void postDoSicoobOcorreSemTransacaoAtiva() throws Exception {
    AtomicBoolean ativa = new AtomicBoolean(true);
    AtomicReference<List<String>> eventosNoHttp = new AtomicReference<>();
    ContextoBoleto c = contextoDeBoleto(agrupamento());
    when(c.billetIssue().issueBillet(any()))
        .thenAnswer(
            inv -> {
              ativa.set(TransactionSynchronizationManager.isActualTransactionActive());
              eventosNoHttp.set(
                  List.copyOf(ctx.getBean(RecordingTransactionManager.class).events()));
              return respostaSicoob();
            });

    c.service().generateBillet(1L, "SN-1", null);

    assertThat(ativa).isFalse();
    assertThat(eventosNoHttp.get()).containsExactly("BEGIN", "COMMIT");
    // Só T1 e T2. Desde a Etapa 2.6 o armazenamento do PDF no R2 não abre transação própria
    // (antes havia um 3º BEGIN/COMMIT segurando conexão durante o upload).
    assertThat(ctx.getBean(RecordingTransactionManager.class).events())
        .containsExactly("BEGIN", "COMMIT", "BEGIN", "COMMIT");
  }

  @Test
  @DisplayName("AUD-002 CORRIGIDO: falha do R2 não desfaz o registro do boleto (R2 roda após T2)")
  void falhaDoR2NaoDesfazOBoleto() throws Exception {
    CombinedScore cs = agrupamento();
    ContextoBoleto c = contextoDeBoleto(cs);
    when(c.billetIssue().issueBillet(any())).thenReturn(respostaSicoob());
    when(c.r2().upload(any(), anyString(), anyString()))
        .thenThrow(new StorageException("Falha ao enviar arquivo para o R2."));

    c.service().generateBillet(1L, "SN-1", null); // não lança mais UnexpectedRollbackException

    // T1 e T2 comitam; a falha do R2 não toca em nenhuma transação (o upload roda fora de
    // qualquer uma desde a Etapa 2.6; antes desfazia um 3º BEGIN, só do armazenamento)
    assertThat(ctx.getBean(RecordingTransactionManager.class).events())
        .containsExactly("BEGIN", "COMMIT", "BEGIN", "COMMIT")
        .doesNotContain("SET_ROLLBACK_ONLY");
    assertThat(cs.isHasBillet()).isTrue();
    assertThat(cs.getOurNumberSicoob()).isEqualTo("NN-1");
    org.mockito.Mockito.verify(c.combinedScoreService()).save(cs);
  }

  @Test
  @DisplayName("Sem falha do R2 a mesma chamada comita T1 e T2 (contraprova de AUD-002)")
  void semFalhaDoR2Comita() throws Exception {
    ContextoBoleto c = contextoDeBoleto(agrupamento());
    when(c.billetIssue().issueBillet(any())).thenReturn(respostaSicoob());
    when(c.r2().upload(any(), anyString(), anyString())).thenReturn("key");

    c.service().generateBillet(1L, "SN-1", null);

    assertThat(ctx.getBean(RecordingTransactionManager.class).events())
        .containsExactly("BEGIN", "COMMIT", "BEGIN", "COMMIT");
  }
}
