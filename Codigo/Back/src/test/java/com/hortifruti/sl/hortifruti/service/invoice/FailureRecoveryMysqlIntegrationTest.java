package com.hortifruti.sl.hortifruti.service.invoice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hortifruti.sl.hortifruti.config.auth.TokenHasher;
import com.hortifruti.sl.hortifruti.dto.billet.BilletRequestSimplified;
import com.hortifruti.sl.hortifruti.dto.billet.BilletResponse;
import com.hortifruti.sl.hortifruti.dto.billet.Pagador;
import com.hortifruti.sl.hortifruti.exception.auth.TokenException;
import com.hortifruti.sl.hortifruti.exception.billet.BilletException;
import com.hortifruti.sl.hortifruti.exception.invoice.InvoiceException;
import com.hortifruti.sl.hortifruti.exception.purchase.BilletMayExistException;
import com.hortifruti.sl.hortifruti.integration.sicoob.BilletHttpClient;
import com.hortifruti.sl.hortifruti.integration.sicoob.SicoobEnvironmentGuard;
import com.hortifruti.sl.hortifruti.model.operation.ExternalOperation;
import com.hortifruti.sl.hortifruti.model.operation.ExternalOperationStatus;
import com.hortifruti.sl.hortifruti.model.operation.ExternalOperationType;
import com.hortifruti.sl.hortifruti.model.purchase.Client;
import com.hortifruti.sl.hortifruti.model.purchase.CombinedScore;
import com.hortifruti.sl.hortifruti.model.purchase.Status;
import com.hortifruti.sl.hortifruti.model.user.RefreshToken;
import com.hortifruti.sl.hortifruti.repository.user.RefreshTokenRepository;
import com.hortifruti.sl.hortifruti.service.billet.BilletCancel;
import com.hortifruti.sl.hortifruti.service.billet.BilletConstants;
import com.hortifruti.sl.hortifruti.service.billet.BilletFactory;
import com.hortifruti.sl.hortifruti.service.billet.BilletFileStorageService;
import com.hortifruti.sl.hortifruti.service.billet.BilletInfoCombinedAndClient;
import com.hortifruti.sl.hortifruti.service.billet.BilletIssue;
import com.hortifruti.sl.hortifruti.service.billet.BilletQuery;
import com.hortifruti.sl.hortifruti.service.billet.BilletService;
import com.hortifruti.sl.hortifruti.service.billet.BilletValidation;
import com.hortifruti.sl.hortifruti.service.billet.SicoobOpenBilletReconciler;
import com.hortifruti.sl.hortifruti.service.operation.ExternalOperationAdminService;
import com.hortifruti.sl.hortifruti.service.operation.ExternalOperationReconciler;
import com.hortifruti.sl.hortifruti.service.purchase.client.ClientService;
import com.hortifruti.sl.hortifruti.service.purchase.combinedscore.CombinedScoreService;
import com.hortifruti.sl.hortifruti.service.user.RefreshTokenService;
import com.hortifruti.sl.hortifruti.util.BrazilTime;
import java.io.IOException;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.ResourceAccessException;

/**
 * RECUPERAÇÃO DE FALHAS contra MySQL 8.4 REAL: timeout, resposta perdida, queda da aplicação e
 * falha de persistência — em NF-e, boleto e baixa de boleto — sempre terminando com a conciliação
 * MANUAL REAL ({@link ExternalOperationAdminService#reconcileNow}, a mesma da API administrativa)
 * concluindo a operação a partir do que o sistema externo (simulado) informa. Não há conciliação
 * periódica automática. Focus e Sicoob são mocks: nenhuma chamada real.
 *
 * <p>"Queda da aplicação" é simulada lançando um {@link Error} no meio do HTTP: ele não é capturado
 * por nenhum {@code catch (Exception)}, então o fluxo para exatamente onde um processo morto
 * pararia — com a operação gravada em T1 e sem T2.
 */
class FailureRecoveryMysqlIntegrationTest extends MysqlIntegrationSupport {

  private static final String AUTORIZADO = "{\"status\":\"autorizado\"}";

  /** Conciliação manual real (a da API administrativa) de todas as operações ainda abertas. */
  private ManualReconciliation conciliacaoManual(ExternalOperationReconciler... reconcilers) {
    return new ManualReconciliation(
        new ExternalOperationAdminService(operationsRepository, operations, List.of(reconcilers)));
  }

  private final class ManualReconciliation {
    private final ExternalOperationAdminService admin;

    ManualReconciliation(ExternalOperationAdminService admin) {
      this.admin = admin;
    }

    /**
     * @return quantas operações abertas foram conciliadas.
     */
    int reconcileStaleOperations() {
      List<ExternalOperation> abertas =
          operationsRepository.findAll().stream().filter(o -> o.getStatus().isOpen()).toList();
      abertas.forEach(o -> admin.reconcileNow(o.getId(), "teste"));
      return abertas.size();
    }
  }

  private ExternalOperationReconciler issueReconciler(Emissao e, FiscalNoteFocusNfeClient focus) {
    return new InvoiceOperationReconcilers.IssueReconciler(
        focus, e.issueInvoice(), operations, mock(FiscalNoteXmlStorageService.class));
  }

  private ExternalOperation unicaOperacao() {
    List<ExternalOperation> ops = operationsRepository.findAll();
    assertThat(ops).hasSize(1);
    return ops.get(0);
  }

  // ============================================================================== NF-e

  @Test
  @DisplayName(
      "NF-e — QUEDA DA APLICAÇÃO entre T1 e T2: operação fica STARTED; a conciliação manual consulta a Focus e registra a NF")
  void nfQuedaDaAplicacao() throws Exception {
    Long id = novoAgrupamento();
    Emissao e = novaEmissao();
    when(e.focus().sendRequest(anyString(), anyString()))
        .thenThrow(new AssertionError("processo morreu"));

    assertThatThrownBy(() -> e.issueInvoice().issueInvoice(id, ""))
        .isInstanceOf(AssertionError.class);

    ExternalOperation op = unicaOperacao();
    assertThat(op.getStatus()).isEqualTo(ExternalOperationStatus.STARTED);
    assertThat(scores.findById(id).orElseThrow().isHasInvoice()).isFalse();
    // reinício da aplicação: reemissão segue bloqueada, sem novo POST
    assertThatThrownBy(() -> e.issueInvoice().issueInvoice(id, ""))
        .hasMessageContaining("em andamento");

    FiscalNoteFocusNfeClient focus = mock(FiscalNoteFocusNfeClient.class);
    when(focus.fetchStatus(op.getExternalRef()))
        .thenReturn(new ObjectMapper().readTree(AUTORIZADO));
    assertThat(conciliacaoManual(issueReconciler(e, focus)).reconcileStaleOperations())
        .isEqualTo(1);

    CombinedScore depois = scores.findById(id).orElseThrow();
    assertThat(depois.isHasInvoice()).isTrue();
    assertThat(depois.getInvoiceRef()).isEqualTo(op.getExternalRef());
    assertThat(operationsRepository.findById(op.getId()).orElseThrow().getStatus())
        .isEqualTo(ExternalOperationStatus.SUCCEEDED);
  }

  @Test
  @DisplayName(
      "NF-e — TIMEOUT + RESPOSTA PERDIDA (a Focus processou; a consulta imediata também falha): UNKNOWN → conciliação manual registra a NF")
  void nfRespostaPerdida() throws Exception {
    Long id = novoAgrupamento();
    Emissao e = novaEmissao();
    when(e.focus().sendRequest(anyString(), anyString()))
        .thenThrow(new InvoiceException("timeout", new ResourceAccessException("Read timed out")));
    when(e.focus().sendGetRequest(anyString(), anyInt()))
        .thenThrow(new InvoiceException("consulta também caiu"));

    assertThatThrownBy(() -> e.issueInvoice().issueInvoice(id, "")).hasMessageContaining("incerto");
    ExternalOperation op = unicaOperacao();
    assertThat(op.getStatus()).isEqualTo(ExternalOperationStatus.UNKNOWN);

    // a Focus voltou ao ar e CONHECE a ref: a emissão tinha acontecido
    FiscalNoteFocusNfeClient focus = mock(FiscalNoteFocusNfeClient.class);
    when(focus.fetchStatus(op.getExternalRef()))
        .thenReturn(new ObjectMapper().readTree(AUTORIZADO));
    conciliacaoManual(issueReconciler(e, focus)).reconcileStaleOperations();

    assertThat(scores.findById(id).orElseThrow().isHasInvoice()).isTrue();
    assertThat(operationsRepository.findById(op.getId()).orElseThrow().getStatus())
        .isEqualTo(ExternalOperationStatus.SUCCEEDED);
  }

  @Test
  @DisplayName(
      "NF-e — TIMEOUT e a Focus NUNCA recebeu (404): UNKNOWN → conciliação manual fecha FAILED e a reemissão é liberada")
  void nfTimeoutSemProcessamento() throws Exception {
    Long id = novoAgrupamento();
    Emissao e = novaEmissao();
    when(e.focus().sendRequest(anyString(), anyString()))
        .thenThrow(new InvoiceException("timeout", new ResourceAccessException("t")));
    when(e.focus().sendGetRequest(anyString(), anyInt())).thenThrow(new InvoiceException("fora"));
    assertThatThrownBy(() -> e.issueInvoice().issueInvoice(id, ""))
        .isInstanceOf(InvoiceException.class);
    ExternalOperation op = unicaOperacao();

    FiscalNoteFocusNfeClient focus = mock(FiscalNoteFocusNfeClient.class);
    when(focus.fetchStatus(op.getExternalRef()))
        .thenThrow(
            new InvoiceException(
                "x",
                HttpClientErrorException.create(HttpStatus.NOT_FOUND, "nf", null, null, null)));
    conciliacaoManual(issueReconciler(e, focus)).reconcileStaleOperations();

    assertThat(operationsRepository.findById(op.getId()).orElseThrow().getStatus())
        .isEqualTo(ExternalOperationStatus.FAILED);
    doReturn(RESPOSTA_OK).when(e.focus()).sendRequest(anyString(), anyString());
    e.issueInvoice().issueInvoice(id, "");
    assertThat(scores.findById(id).orElseThrow().isHasInvoice()).isTrue();
  }

  @Test
  @DisplayName(
      "NF-e — a Focus segue FORA DO AR na conciliação: a operação permanece aberta e só conta tentativas")
  void nfConciliacaoComFocusForaDoAr() throws Exception {
    Long id = novoAgrupamento();
    Emissao e = novaEmissao();
    when(e.focus().sendRequest(anyString(), anyString())).thenThrow(new AssertionError("crash"));
    assertThatThrownBy(() -> e.issueInvoice().issueInvoice(id, ""))
        .isInstanceOf(AssertionError.class);
    FiscalNoteFocusNfeClient focus = mock(FiscalNoteFocusNfeClient.class);
    when(focus.fetchStatus(anyString()))
        .thenThrow(new InvoiceException("x", new ResourceAccessException("fora")));

    var conciliacao = conciliacaoManual(issueReconciler(e, focus));
    conciliacao.reconcileStaleOperations();
    conciliacao.reconcileStaleOperations();

    ExternalOperation op = unicaOperacao();
    assertThat(op.getStatus()).isEqualTo(ExternalOperationStatus.STARTED);
    assertThat(op.getAttempts()).isEqualTo(2);
    assertThat(scores.findById(id).orElseThrow().isHasInvoice()).isFalse();
  }

  // ============================================================================== Boleto

  private record BoletoCtx(
      BilletService service, BilletIssue issue, BilletQuery query, CombinedScoreService css) {}

  private CombinedScoreService realCombinedScoreService() {
    CombinedScoreService css = mock(CombinedScoreService.class, Mockito.CALLS_REAL_METHODS);
    ReflectionTestUtils.setField(css, "combinedScoreRepository", scores);
    return css;
  }

  private BoletoCtx novoBoleto() throws Exception {
    CombinedScoreService css = realCombinedScoreService();
    BilletFactory factory = mock(BilletFactory.class);
    BilletIssue issue = mock(BilletIssue.class);
    BilletQuery query = mock(BilletQuery.class);
    BilletInfoCombinedAndClient info = mock(BilletInfoCombinedAndClient.class);
    SicoobEnvironmentGuard guard = mock(SicoobEnvironmentGuard.class);
    when(guard.isBlocked()).thenReturn(false);
    when(info.findClientById(10L)).thenReturn(Client.builder().id(10L).clientName("ACME").build());
    Pagador pagador = new Pagador("1", "ACME", "R", "B", "BH", "3", "MG");
    when(factory.createPagadorFromClient(any())).thenReturn(pagador);
    when(factory.createBilletRequest(any(), anyLong(), any(), anyString()))
        .thenReturn(
            new BilletRequestSimplified(
                "2026-03-02", "SN-1", BigDecimal.TEN, "2026-03-17", pagador));
    BilletService service =
        new BilletService(
            css,
            mock(ClientService.class),
            factory,
            issue,
            query,
            mock(BilletCancel.class),
            info,
            mock(BilletFileStorageService.class),
            mock(SicoobOpenBilletReconciler.class),
            guard,
            operations,
            tx);
    return new BoletoCtx(service, issue, query, css);
  }

  private ExternalOperationReconciler billetIssueReconciler(BoletoCtx c) {
    return new com.hortifruti.sl.hortifruti.service.billet.BilletIssueReconciler(
        c.query(), c.service(), c.css(), operations);
  }

  private BilletResponse noSicoob(String situacao) {
    return new BilletResponse(
        "ACME", "2026-03-02", "2026-03-17", "SN-1", "NN-1", situacao, BigDecimal.TEN, 1L);
  }

  @Test
  @DisplayName(
      "Boleto — QUEDA DA APLICAÇÃO durante o POST: STARTED; a conciliação manual acha o boleto no Sicoob por seuNumero e registra")
  void boletoQuedaDaAplicacao() throws Exception {
    Long id = novoAgrupamento();
    BoletoCtx c = novoBoleto();
    when(c.issue().issueBillet(any())).thenThrow(new AssertionError("processo morreu"));

    assertThatThrownBy(() -> c.service().generateBillet(id, "SN-1", null))
        .isInstanceOf(AssertionError.class);
    ExternalOperation op = unicaOperacao();
    assertThat(op.getStatus()).isEqualTo(ExternalOperationStatus.STARTED);
    assertThatThrownBy(() -> c.service().generateBillet(id, "SN-2", null))
        .hasMessageContaining("em andamento");

    when(c.query().findBySeuNumero(10L, "SN-1")).thenReturn(noSicoob("Em Aberto"));
    conciliacaoManual(billetIssueReconciler(c)).reconcileStaleOperations();

    CombinedScore depois = scores.findById(id).orElseThrow();
    assertThat(depois.isHasBillet()).isTrue();
    assertThat(depois.getOurNumberSicoob()).isEqualTo("NN-1");
    assertThat(operationsRepository.findById(op.getId()).orElseThrow().getStatus())
        .isEqualTo(ExternalOperationStatus.SUCCEEDED);
  }

  @Test
  @DisplayName(
      "Boleto — FALHA DE PERSISTÊNCIA em T2 (Sicoob emitiu): BilletMayExist + EXTERNAL_CONFIRMED; o conciliação manual registra sem reemitir")
  void boletoFalhaDePersistencia() throws Exception {
    Long id = novoAgrupamento();
    BoletoCtx c = novoBoleto();
    java.util.Map<String, Object> corpo = new java.util.HashMap<>();
    corpo.put("pdf", new byte[] {1});
    corpo.put("nossoNumero", "NN-1");
    corpo.put("seuNumero", "SN-1");
    when(c.issue().issueBillet(any())).thenReturn(corpo);
    doThrow(new IllegalStateException("db caiu em T2"))
        .doCallRealMethod()
        .when(c.css())
        .save(any());

    assertThatThrownBy(() -> c.service().generateBillet(id, "SN-1", null))
        .isInstanceOf(BilletMayExistException.class);

    assertThat(scores.findById(id).orElseThrow().isHasBillet()).isFalse(); // rollback real
    ExternalOperation op = unicaOperacao();
    assertThat(op.getStatus()).isEqualTo(ExternalOperationStatus.EXTERNAL_CONFIRMED);

    when(c.query().findBySeuNumero(10L, "SN-1")).thenReturn(noSicoob("Em Aberto"));
    conciliacaoManual(billetIssueReconciler(c)).reconcileStaleOperations();

    assertThat(scores.findById(id).orElseThrow().isHasBillet()).isTrue();
    assertThat(operationsRepository.findById(op.getId()).orElseThrow().getStatus())
        .isEqualTo(ExternalOperationStatus.SUCCEEDED);
    org.mockito.Mockito.verify(c.issue(), org.mockito.Mockito.times(1)).issueBillet(any());
  }

  @Test
  @DisplayName(
      "Boleto — TIMEOUT sem boleto criado: UNKNOWN → conciliação manual (consulta OK, ausente) fecha FAILED e libera")
  void boletoTimeoutSemBoleto() throws Exception {
    Long id = novoAgrupamento();
    BoletoCtx c = novoBoleto();
    when(c.issue().issueBillet(any()))
        .thenThrow(new BilletException("timeout", new ResourceAccessException("t")));
    when(c.query().findBySeuNumero(10L, "SN-1")).thenThrow(new BilletException("consulta caiu"));

    assertThatThrownBy(() -> c.service().generateBillet(id, "SN-1", null))
        .isInstanceOf(BilletMayExistException.class);
    ExternalOperation op = unicaOperacao();
    assertThat(op.getStatus()).isEqualTo(ExternalOperationStatus.UNKNOWN);

    doReturn(null).when(c.query()).findBySeuNumero(10L, "SN-1");
    conciliacaoManual(billetIssueReconciler(c)).reconcileStaleOperations();

    assertThat(operationsRepository.findById(op.getId()).orElseThrow().getStatus())
        .isEqualTo(ExternalOperationStatus.FAILED);
    assertThat(scores.findById(id).orElseThrow().isHasBillet()).isFalse();
  }

  @Test
  @DisplayName(
      "Baixa de boleto — TIMEOUT: UNKNOWN; a conciliação manual vê 'Baixado' no Sicoob e aplica a baixa SÓ no agrupamento certo")
  void baixaComTimeoutConciliada() throws Exception {
    Long alvo = novoAgrupamento();
    Long outro = novoAgrupamento();
    tx.executeWithoutResult(
        s -> {
          CombinedScore a = scores.findById(alvo).orElseThrow();
          a.registrarBoleto("NN-1", "SN-IGUAL");
          scores.save(a);
          CombinedScore b = scores.findById(outro).orElseThrow();
          b.registrarBoleto("NN-2", "SN-IGUAL"); // mesmo seuNumero (AUD-004)
          b.confirmarPagamento();
          scores.save(b);
        });
    CombinedScoreService css = realCombinedScoreService();
    BilletHttpClient http = mock(BilletHttpClient.class);
    BilletConstants constants = mock(BilletConstants.class);
    when(constants.getBASE_URL()).thenReturn("/b/");
    BilletInfoCombinedAndClient info = mock(BilletInfoCombinedAndClient.class);
    when(info.findCombinedScoreById(alvo)).thenAnswer(i -> scores.findById(alvo).orElseThrow());
    BilletCancel cancel =
        new BilletCancel(
            css,
            http,
            constants,
            mock(BilletValidation.class),
            info,
            mock(BilletFileStorageService.class),
            operations);
    when(http.postCancel(anyString(), any())).thenThrow(new IOException("Read timed out"));

    assertThatThrownBy(() -> cancel.cancelBillet(alvo)).isInstanceOf(BilletException.class);
    ExternalOperation op = unicaOperacao();
    assertThat(op.getOperationType()).isEqualTo(ExternalOperationType.BILLET_CANCEL);
    assertThat(op.getStatus()).isEqualTo(ExternalOperationStatus.UNKNOWN);

    BilletQuery query = mock(BilletQuery.class);
    when(query.getBilletByOurNumber("NN-1")).thenReturn(noSicoob("Baixado"));
    conciliacaoManual(
            new com.hortifruti.sl.hortifruti.service.billet.BilletCancelReconciler(
                query, cancel, operations))
        .reconcileStaleOperations();

    assertThat(scores.findById(alvo).orElseThrow().isHasBillet()).isFalse();
    assertThat(scores.findById(alvo).orElseThrow().getStatus()).isEqualTo(Status.CANCELADO);
    // o outro agrupamento (mesmo seuNumero, já PAGO) NÃO foi tocado
    CombinedScore intacto = scores.findById(outro).orElseThrow();
    assertThat(intacto.getStatus()).isEqualTo(Status.PAGO);
    assertThat(intacto.isHasBillet()).isTrue();
    assertThat(operationsRepository.findById(op.getId()).orElseThrow().getStatus())
        .isEqualTo(ExternalOperationStatus.SUCCEEDED);
  }

  // ============================================================================== AUD-001

  @Test
  @DisplayName(
      "AUD-001 (MySQL real): reuso de refresh token revogado REVOGA todas as sessões ativas e a revogação PERSISTE")
  void reusoDeRefreshTokenPersisteARevogacaoEmMassa() {
    RefreshTokenRepository tokens = ctx.getBean(RefreshTokenRepository.class);
    RefreshTokenService service = ctx.getBean(RefreshTokenService.class);
    TokenHasher hasher = new TokenHasher();
    LocalDateTime futuro = BrazilTime.now().plusDays(1);
    tx.executeWithoutResult(
        s -> {
          tokens.save(
              RefreshToken.builder()
                  .tokenHash(hasher.hash("velho"))
                  .userId(7L)
                  .expiresAt(futuro)
                  .revokedAt(BrazilTime.now().minusHours(1))
                  .build());
          tokens.save(
              RefreshToken.builder()
                  .tokenHash(hasher.hash("sessao-a"))
                  .userId(7L)
                  .expiresAt(futuro)
                  .build());
          tokens.save(
              RefreshToken.builder()
                  .tokenHash(hasher.hash("sessao-b"))
                  .userId(7L)
                  .expiresAt(futuro)
                  .build());
          tokens.save(
              RefreshToken.builder()
                  .tokenHash(hasher.hash("outro-usuario"))
                  .userId(8L)
                  .expiresAt(futuro)
                  .build());
        });

    assertThatThrownBy(() -> service.rotate("velho")).isInstanceOf(TokenException.class);

    assertThat(tokens.findByTokenHash(hasher.hash("sessao-a")).orElseThrow().getRevokedAt())
        .isNotNull();
    assertThat(tokens.findByTokenHash(hasher.hash("sessao-b")).orElseThrow().getRevokedAt())
        .isNotNull();
    // só o usuário comprometido é afetado
    assertThat(tokens.findByTokenHash(hasher.hash("outro-usuario")).orElseThrow().getRevokedAt())
        .isNull();
  }
}
