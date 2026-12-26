package com.hortifruti.sl.hortifruti.service.billet;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.hortifruti.sl.hortifruti.dto.billet.BilletRequestSimplified;
import com.hortifruti.sl.hortifruti.dto.billet.BilletResponse;
import com.hortifruti.sl.hortifruti.dto.billet.Pagador;
import com.hortifruti.sl.hortifruti.exception.billet.BilletException;
import com.hortifruti.sl.hortifruti.exception.purchase.CombinedScoreException;
import com.hortifruti.sl.hortifruti.integration.sicoob.SicoobEnvironmentGuard;
import com.hortifruti.sl.hortifruti.model.operation.ExternalOperation;
import com.hortifruti.sl.hortifruti.model.operation.ExternalOperationType;
import com.hortifruti.sl.hortifruti.model.purchase.Client;
import com.hortifruti.sl.hortifruti.model.purchase.CombinedScore;
import com.hortifruti.sl.hortifruti.model.purchase.Status;
import com.hortifruti.sl.hortifruti.service.operation.ExternalOperationService;
import com.hortifruti.sl.hortifruti.service.purchase.client.ClientService;
import com.hortifruti.sl.hortifruti.service.purchase.combinedscore.CombinedScoreService;
import com.hortifruti.sl.hortifruti.support.RecordingTransactionManager;
import java.io.IOException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Testes de {@link BilletService}. Nenhuma chamada real ao Sicoob. Nasceu como caracterização da
 * Etapa 0; na Etapa 1 a geração passou a T1 / HTTP / T2 e os testes que descreviam o comportamento
 * antigo foram INVERTIDOS de propósito (marcados "ETAPA 1"). O comportamento transacional real
 * (proxies) está em {@code TransactionBoundaryCharacterizationTest}.
 */
@ExtendWith(MockitoExtension.class)
class BilletServiceCharacterizationTest {

  private static final long ID = 1L;

  @Mock CombinedScoreService combinedScoreService;
  @Mock ClientService clientService;
  @Mock BilletFactory billetFactory;
  @Mock BilletIssue billetIssue;
  @Mock BilletQuery billetQuery;
  @Mock BilletCancel billetCancel;
  @Mock BilletInfoCombinedAndClient billetInfoCombinedAndClient;
  @Mock BilletFileStorageService billetFileStorageService;
  @Mock SicoobOpenBilletReconciler sicoobOpenBilletReconciler;
  @Mock SicoobEnvironmentGuard sicoobEnvironmentGuard;

  @Mock ExternalOperationService operations;

  BilletService service;
  RecordingTransactionManager transactionManager;
  private static final long OP_ID = 55L;

  private CombinedScore combinedScore;
  private final Pagador pagador =
      new Pagador("123", "ACME", "Rua A", "Centro", "BH", "30000000", "MG");
  private final BilletRequestSimplified requisicao =
      new BilletRequestSimplified("2026-03-02", "SN-1", BigDecimal.TEN, "2026-03-17", pagador);
  private static final byte[] PDF = {'%', 'P', 'D', 'F'};

  @BeforeEach
  void setUp() {
    transactionManager = new RecordingTransactionManager();
    service =
        new BilletService(
            combinedScoreService,
            clientService,
            billetFactory,
            billetIssue,
            billetQuery,
            billetCancel,
            billetInfoCombinedAndClient,
            billetFileStorageService,
            sicoobOpenBilletReconciler,
            sicoobEnvironmentGuard,
            operations,
            new TransactionTemplate(transactionManager));
    ExternalOperation op = ExternalOperation.start(ExternalOperationType.BILLET_ISSUE, ID, "SN-1");
    ReflectionTestUtils.setField(op, "id", OP_ID);
    org.mockito.Mockito.lenient().when(operations.begin(any(), any(), anyString())).thenReturn(op);
    org.mockito.Mockito.lenient()
        .when(operations.findOpen(any(), any()))
        .thenReturn(Optional.empty());
    combinedScore =
        CombinedScore.builder()
            .id(ID)
            .clientId(10L)
            .totalValue(BigDecimal.TEN)
            .dueDate(LocalDate.of(2026, 3, 17))
            .build();
    combinedScore.abrir();
  }

  /** Sicoob liberado (profile prod) e caminho até a emissão. */
  private void stubCaminhoAteAEmissao() throws IOException {
    when(sicoobEnvironmentGuard.isBlocked()).thenReturn(false);
    org.mockito.Mockito.lenient()
        .when(combinedScoreService.findByIdForUpdate(ID))
        .thenReturn(combinedScore);
    org.mockito.Mockito.lenient()
        .when(billetInfoCombinedAndClient.findClientById(10L))
        .thenReturn(Client.builder().id(10L).clientName("ACME").build());
    org.mockito.Mockito.lenient()
        .when(billetFactory.createPagadorFromClient(any()))
        .thenReturn(pagador);
    org.mockito.Mockito.lenient()
        .when(billetFactory.createBilletRequest(any(), eq(ID), eq(pagador), anyString()))
        .thenReturn(requisicao);
  }

  private static Map<String, Object> respostaSicoob(String nosso, String seu) {
    Map<String, Object> corpo = new HashMap<>();
    corpo.put("pdf", PDF);
    corpo.put("nossoNumero", nosso);
    corpo.put("seuNumero", seu);
    return corpo;
  }

  // ---------------------------------------------------------------------------------------------
  // Guard de ambiente
  // ---------------------------------------------------------------------------------------------

  @Test
  @DisplayName("Fora de prod: devolve HTTP 200 com PDF VAZIO sem tocar Sicoob nem banco (AUD-015)")
  void ambienteBloqueadoDevolvePdfVazio() throws Exception {
    when(sicoobEnvironmentGuard.isBlocked()).thenReturn(true);

    BilletPdf resposta = service.generateBillet(ID, "SN-1", null);

    assertThat(resposta.content()).isEmpty();
    assertThat(resposta.fileName()).isNull();
    verifyNoInteractions(combinedScoreService, billetIssue, billetFileStorageService);
  }

  @Test
  @DisplayName("Fora de prod: cancelar boleto devolve 200 com corpo vazio (sem cancelar nada)")
  void cancelamentoBloqueadoDevolveOkVazio() throws Exception {
    when(sicoobEnvironmentGuard.isBlocked()).thenReturn(true);

    BilletCancelResult resposta = service.cancelBillet(ID);

    assertThat(resposta.outcome()).isEqualTo(BilletCancelResult.Outcome.BAIXA_ACEITA_COM_CORPO);
    assertThat(resposta.message()).isEmpty();
    verifyNoInteractions(billetCancel);
  }

  // ---------------------------------------------------------------------------------------------
  // Emissão bem-sucedida
  // ---------------------------------------------------------------------------------------------

  @Test
  @DisplayName("Sucesso: registra nosso/seu número, armazena o PDF e devolve o PDF")
  void emissaoBemSucedida() throws Exception {
    stubCaminhoAteAEmissao();
    when(billetIssue.issueBillet(requisicao)).thenReturn(respostaSicoob("NN-1", "SN-1"));

    BilletPdf resposta = service.generateBillet(ID, "SN-1", null);

    assertThat(resposta.content()).isEqualTo(PDF);
    assertThat(resposta.fileName()).isEqualTo("BOL-SN-1.pdf");

    assertThat(combinedScore.isHasBillet()).isTrue();
    assertThat(combinedScore.getOurNumberSicoob()).isEqualTo("NN-1");
    assertThat(combinedScore.getYourNumber()).isEqualTo("SN-1");
    assertThat(combinedScore.getStatus()).isEqualTo(Status.PENDENTE);
    verify(combinedScoreService).save(combinedScore);
    verify(billetFileStorageService).saveBilletFile(ID, PDF);
  }

  @Test
  @DisplayName(
      "ETAPA 1: vencimento diferente é ENVIADO ao Sicoob mas só gravado em T2, junto com o boleto")
  void vencimentoCustomizadoDiferenteEhGravadoSoEmT2() throws Exception {
    stubCaminhoAteAEmissao();
    org.mockito.ArgumentCaptor<BilletRequestSimplified> enviado =
        org.mockito.ArgumentCaptor.forClass(BilletRequestSimplified.class);
    when(billetIssue.issueBillet(enviado.capture()))
        .thenAnswer(
            inv -> {
              // no instante do HTTP o vencimento local ainda é o antigo (nada foi gravado antes do
              // boleto)
              assertThat(combinedScore.getDueDate()).isEqualTo(LocalDate.of(2026, 3, 17));
              return respostaSicoob("NN-1", "SN-1");
            });

    service.generateBillet(ID, "SN-1", "2026-04-10");

    assertThat(enviado.getValue().dataVencimento()).isEqualTo("2026-04-10");
    assertThat(combinedScore.getDueDate()).isEqualTo(LocalDate.of(2026, 4, 10));
    // um único save (T2): antes eram dois, e o do vencimento era desfeito se a emissão falhasse
    verify(combinedScoreService, times(1)).save(combinedScore);
  }

  @Test
  @DisplayName("ETAPA 1: emissão que falha NÃO deixa o vencimento alterado no agrupamento")
  void falhaNaoAlteraVencimento() throws Exception {
    stubCaminhoAteAEmissao();
    when(billetIssue.issueBillet(any())).thenThrow(new BilletException("Sicoob fora do ar"));
    when(billetQuery.findBySeuNumero(10L, "SN-1")).thenReturn(null);

    assertThatThrownBy(() -> service.generateBillet(ID, "SN-1", "2026-04-10"))
        .isInstanceOf(CombinedScoreException.class);

    assertThat(combinedScore.getDueDate()).isEqualTo(LocalDate.of(2026, 3, 17));
    verify(combinedScoreService, never()).save(any());
  }

  @Test
  @DisplayName("Vencimento informado igual ao atual: não faz o save extra")
  void vencimentoIgualNaoSalvaDeNovo() throws Exception {
    stubCaminhoAteAEmissao();
    when(billetIssue.issueBillet(any())).thenReturn(respostaSicoob("NN-1", "SN-1"));

    service.generateBillet(ID, "SN-1", "2026-03-17");

    verify(combinedScoreService, times(1)).save(combinedScore);
  }

  @Test
  @DisplayName("Vencimento em branco é ignorado")
  void vencimentoEmBrancoEhIgnorado() throws Exception {
    stubCaminhoAteAEmissao();
    when(billetIssue.issueBillet(any())).thenReturn(respostaSicoob("NN-1", "SN-1"));

    service.generateBillet(ID, "SN-1", "   ");

    assertThat(combinedScore.getDueDate()).isEqualTo(LocalDate.of(2026, 3, 17));
  }

  @Test
  @DisplayName(
      "ETAPA 1 (H-08 invertido): vencimento inválido é erro de validação, sem consultar o Sicoob")
  void vencimentoInvalidoNaoReconcilia() throws Exception {
    stubCaminhoAteAEmissao();

    assertThatThrownBy(() -> service.generateBillet(ID, "SN-1", "10/04/2026"))
        .isInstanceOf(CombinedScoreException.class)
        .hasMessageStartingWith("Erro ao gerar o boleto:");

    verify(billetIssue, never()).issueBillet(any());
    verify(billetQuery, never()).findBySeuNumero(anyLong(), anyString());
    verify(operations, never()).begin(any(), any(), anyString());
  }

  // ---------------------------------------------------------------------------------------------
  // Duplicidade
  // ---------------------------------------------------------------------------------------------

  @Test
  @DisplayName("Segunda emissão (hasBillet=true) é recusada sem chamar o Sicoob")
  void segundaEmissaoEhRecusada() throws Exception {
    combinedScore.registrarBoleto("NN-0", "SN-0");
    when(sicoobEnvironmentGuard.isBlocked()).thenReturn(false);
    when(combinedScoreService.findByIdForUpdate(ID)).thenReturn(combinedScore);

    assertThatThrownBy(() -> service.generateBillet(ID, "SN-1", null))
        .isInstanceOf(CombinedScoreException.class)
        .hasMessage("Boleto já foi gerado para este agrupamento (id 1).");

    verify(billetIssue, never()).issueBillet(any());
    verify(combinedScoreService, never()).save(any());
  }

  // ---------------------------------------------------------------------------------------------
  // Falha de comunicação + reconciliação por seuNumero
  // ---------------------------------------------------------------------------------------------

  @Test
  @DisplayName(
      "Timeout na emissão + Sicoob já conhece o seuNumero: reaproveita (2ª via) e registra")
  void falhaComReconciliacaoPositivaTrataComoEmitido() throws Exception {
    stubCaminhoAteAEmissao();
    when(billetIssue.issueBillet(any())).thenThrow(new BilletException("timeout"));
    when(billetQuery.findBySeuNumero(10L, "SN-1"))
        .thenReturn(
            new BilletResponse(
                "ACME",
                "2026-03-02",
                "2026-03-17",
                "SN-1",
                "NN-9",
                "EM_ABERTO",
                BigDecimal.TEN,
                ID));
    when(billetIssue.issueCopyByOurNumber("NN-9"))
        .thenReturn(new BilletPdf(PDF, "SEGUNDA-VIA-BOL-NN-9.pdf"));

    BilletPdf resposta = service.generateBillet(ID, "SN-1", null);

    assertThat(resposta.content()).isEqualTo(PDF);
    assertThat(combinedScore.isHasBillet()).isTrue();
    assertThat(combinedScore.getOurNumberSicoob()).isEqualTo("NN-9");
    assertThat(combinedScore.getYourNumber()).isEqualTo("SN-1");
    verify(combinedScoreService).save(combinedScore);
  }

  @Test
  @DisplayName(
      "Falha na emissão + Sicoob NÃO conhece o seuNumero: erro ao usuário, nada registrado")
  void falhaSemReconciliacaoReportaErro() throws Exception {
    stubCaminhoAteAEmissao();
    BilletException causa = new BilletException("Sicoob fora do ar");
    when(billetIssue.issueBillet(any())).thenThrow(causa);
    when(billetQuery.findBySeuNumero(10L, "SN-1")).thenReturn(null);

    assertThatThrownBy(() -> service.generateBillet(ID, "SN-1", null))
        .isInstanceOf(CombinedScoreException.class)
        .hasMessageStartingWith("Erro ao gerar o boleto: Sicoob fora do ar")
        .hasMessageContaining("resultado no Sicoob é incerto")
        .isInstanceOf(com.hortifruti.sl.hortifruti.exception.purchase.BilletMayExistException.class)
        .hasCause(causa);

    assertThat(combinedScore.isHasBillet()).isFalse();
    verify(combinedScoreService, never()).save(any());
    verify(billetFileStorageService, never()).saveBilletFile(anyLong(), any());
    // ETAPA 1: falha de comunicação => UNKNOWN (bloqueia reemissão até a conciliação decidir)
    verify(operations).markUnknown(eq(OP_ID), anyString());
    verify(operations, never()).markFailed(anyLong(), anyString());
  }

  @Test
  @DisplayName(
      "ETAPA 1: Sicoob RECUSA (4xx) e a consulta confirma que não existe => FAILED, reemissão liberada")
  void recusaDoSicoobComConsultaNegativaLiberaReemissao() throws Exception {
    stubCaminhoAteAEmissao();
    when(billetIssue.issueBillet(any()))
        .thenThrow(
            new BilletException(
                "Erro na requisição para emitir o boleto.",
                org.springframework.web.client.HttpClientErrorException.create(
                    org.springframework.http.HttpStatus.BAD_REQUEST, "bad", null, null, null)));
    when(billetQuery.findBySeuNumero(10L, "SN-1")).thenReturn(null);

    assertThatThrownBy(() -> service.generateBillet(ID, "SN-1", null))
        .isInstanceOf(CombinedScoreException.class)
        .isNotInstanceOf(
            com.hortifruti.sl.hortifruti.exception.purchase.BilletMayExistException.class)
        .hasMessageNotContaining("incerto");

    verify(operations).markFailed(eq(OP_ID), anyString());
    verify(operations, never()).markUnknown(anyLong(), anyString());
  }

  @Test
  @DisplayName("ETAPA 1: operação de boleto aberta bloqueia nova emissão sem tocar o Sicoob")
  void operacaoAbertaBloqueiaNovaEmissao() throws Exception {
    when(sicoobEnvironmentGuard.isBlocked()).thenReturn(false);
    when(combinedScoreService.findByIdForUpdate(ID)).thenReturn(combinedScore);
    ExternalOperation aberta =
        ExternalOperation.start(ExternalOperationType.BILLET_ISSUE, ID, "SN-ABERTO");
    when(operations.findOpen(ID, ExternalOperationType.BILLET_ISSUE))
        .thenReturn(Optional.of(aberta));

    assertThatThrownBy(() -> service.generateBillet(ID, "SN-2", null))
        .isInstanceOf(CombinedScoreException.class)
        .hasMessageContaining("emissão de boleto em andamento")
        .hasMessageContaining("SN-ABERTO");

    verify(billetIssue, never()).issueBillet(any());
    verify(operations, never()).begin(any(), any(), anyString());
  }

  @Test
  @DisplayName(
      "ETAPA 1: o seuNumero é registrado na operação ANTES do POST e a operação fecha em T2")
  void operacaoRegistraSeuNumeroEFechaEmT2() throws Exception {
    stubCaminhoAteAEmissao();
    when(billetIssue.issueBillet(any())).thenReturn(respostaSicoob("NN-1", "SN-1"));

    service.generateBillet(ID, "SN-1", null);

    org.mockito.InOrder ordem = org.mockito.Mockito.inOrder(operations, billetIssue);
    ordem.verify(operations).begin(ExternalOperationType.BILLET_ISSUE, ID, "SN-1");
    ordem.verify(billetIssue).issueBillet(any());
    ordem.verify(operations).markSucceeded(OP_ID);
  }

  @Test
  @DisplayName(
      "ETAPA 1: registerIssuedBillet é idempotente (conciliação após T2 já aplicado só fecha a operação)")
  void registroDoBoletoEhIdempotente() {
    combinedScore.registrarBoleto("NN-1", "SN-1");
    when(combinedScoreService.findByIdForUpdate(ID)).thenReturn(combinedScore);

    service.registerIssuedBillet(ID, "NN-1", "SN-1", null, OP_ID);

    verify(combinedScoreService, never()).save(any());
    verify(operations).markSucceeded(OP_ID);
  }

  @Test
  @DisplayName(
      "ETAPA 1: registerIssuedBillet recusa registrar outro nosso número num agrupamento que já tem boleto")
  void registroDeOutroBoletoExigeConferenciaManual() {
    combinedScore.registrarBoleto("NN-0", "SN-0");
    when(combinedScoreService.findByIdForUpdate(ID)).thenReturn(combinedScore);

    assertThatThrownBy(() -> service.registerIssuedBillet(ID, "NN-9", "SN-9", null, OP_ID))
        .isInstanceOf(CombinedScoreException.class)
        .hasMessageContaining("conferência manual");
    verify(operations, never()).markSucceeded(anyLong());
  }

  @Test
  @DisplayName(
      "Falha na emissão + consulta de reconciliação também falha: reporta a falha ORIGINAL")
  void reconciliacaoQueFalhaReportaFalhaOriginal() throws Exception {
    stubCaminhoAteAEmissao();
    when(billetIssue.issueBillet(any())).thenThrow(new BilletException("falha original"));
    when(billetQuery.findBySeuNumero(10L, "SN-1")).thenThrow(new BilletException("consulta caiu"));

    assertThatThrownBy(() -> service.generateBillet(ID, "SN-1", null))
        .isInstanceOf(CombinedScoreException.class)
        .hasMessageStartingWith("Erro ao gerar o boleto: falha original");
    verify(operations).markUnknown(eq(OP_ID), anyString());
  }

  @Test
  @DisplayName("Resposta do Sicoob com corpo vazio vira erro (e tenta reconciliar)")
  void corpoVazioViraErro() throws Exception {
    stubCaminhoAteAEmissao();
    when(billetIssue.issueBillet(any())).thenReturn(null);
    when(billetQuery.findBySeuNumero(10L, "SN-1")).thenReturn(null);

    assertThatThrownBy(() -> service.generateBillet(ID, "SN-1", null))
        .isInstanceOf(CombinedScoreException.class)
        .hasMessageStartingWith(
            "Erro ao gerar o boleto: Erro ao processar a resposta da API: corpo vazio.");
  }

  // ---------------------------------------------------------------------------------------------
  // Falhas pós-emissão
  // ---------------------------------------------------------------------------------------------

  @Test
  @DisplayName("Falha ao registrar localmente após emitir: mensagem manda NÃO gerar outro boleto")
  void falhaAoRegistrarLocalmente() throws Exception {
    stubCaminhoAteAEmissao();
    when(billetIssue.issueBillet(any())).thenReturn(respostaSicoob("NN-1", "SN-1"));
    when(combinedScoreService.save(any())).thenThrow(new IllegalStateException("db down"));

    assertThatThrownBy(() -> service.generateBillet(ID, "SN-1", null))
        .isInstanceOf(CombinedScoreException.class)
        .isInstanceOf(com.hortifruti.sl.hortifruti.exception.purchase.BilletMayExistException.class)
        .hasMessageContaining("O boleto FOI emitido com sucesso no Sicoob (nosso número=NN-1)")
        .hasMessageContaining("NÃO gere outro boleto");
    verify(billetFileStorageService, never()).saveBilletFile(anyLong(), any());
    // ETAPA 1: a operação não se perde — fica EXTERNAL_CONFIRMED para a conciliação concluir
    verify(operations).markExternalConfirmed(eq(OP_ID), anyString());
  }

  @Test
  @DisplayName("Falha no armazenamento do PDF é capturada: a resposta ainda traz o PDF")
  void falhaNoArmazenamentoNaoImpedeAResposta() throws Exception {
    stubCaminhoAteAEmissao();
    when(billetIssue.issueBillet(any())).thenReturn(respostaSicoob("NN-1", "SN-1"));
    doThrow(new RuntimeException("r2 fora")).when(billetFileStorageService).saveBilletFile(ID, PDF);

    BilletPdf resposta = service.generateBillet(ID, "SN-1", null);

    assertThat(resposta.content()).isEqualTo(PDF);
    assertThat(combinedScore.isHasBillet()).isTrue();
    // ETAPA 1: o R2 roda após T2, então a falha dele não desfaz o registro (AUD-002 corrigido)
  }

  // ---------------------------------------------------------------------------------------------
  // Outros métodos públicos
  // ---------------------------------------------------------------------------------------------

  @Test
  void marcarComoPagoExigeBoletoAssociado() {
    when(billetInfoCombinedAndClient.findCombinedScoreById(ID)).thenReturn(combinedScore);

    assertThatThrownBy(() -> service.markBilletAsPaid(ID))
        .isInstanceOf(CombinedScoreException.class)
        .hasMessage("Agrupamento não possui boleto associado.");
  }

  @Test
  void marcarComoPagoRecusaJaPago() {
    combinedScore.registrarBoleto("NN", "SN");
    combinedScore.confirmarPagamento();
    when(billetInfoCombinedAndClient.findCombinedScoreById(ID)).thenReturn(combinedScore);

    assertThatThrownBy(() -> service.markBilletAsPaid(ID))
        .isInstanceOf(CombinedScoreException.class)
        .hasMessage("O pagamento deste agrupamento já foi confirmado.");
  }

  @Test
  void marcarComoPagoDelegaParaUpdateStatus() {
    combinedScore.registrarBoleto("NN", "SN");
    when(billetInfoCombinedAndClient.findCombinedScoreById(ID)).thenReturn(combinedScore);

    service.markBilletAsPaid(ID);

    verify(combinedScoreService).updateStatus(ID, Status.PAGO);
  }
}
