package com.hortifruti.sl.hortifruti.service.invoice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.hortifruti.sl.hortifruti.dto.invoice.AddressRequest;
import com.hortifruti.sl.hortifruti.dto.invoice.InvoiceResponse;
import com.hortifruti.sl.hortifruti.dto.invoice.IssueInvoiceRequest;
import com.hortifruti.sl.hortifruti.dto.invoice.RecipientRequest;
import com.hortifruti.sl.hortifruti.exception.invoice.InvoiceException;
import com.hortifruti.sl.hortifruti.integration.focus.FocusNfeApiClient;
import com.hortifruti.sl.hortifruti.model.operation.ExternalOperation;
import com.hortifruti.sl.hortifruti.model.operation.ExternalOperationType;
import com.hortifruti.sl.hortifruti.model.purchase.Client;
import com.hortifruti.sl.hortifruti.model.purchase.CombinedScore;
import com.hortifruti.sl.hortifruti.service.invoice.factory.InvoiceItem;
import com.hortifruti.sl.hortifruti.service.invoice.factory.InvoicePayload;
import com.hortifruti.sl.hortifruti.service.invoice.factory.Recipient;
import com.hortifruti.sl.hortifruti.service.operation.ExternalOperationService;
import com.hortifruti.sl.hortifruti.service.purchase.client.ClientService;
import com.hortifruti.sl.hortifruti.service.purchase.combinedscore.CombinedScoreService;
import com.hortifruti.sl.hortifruti.support.RecordingTransactionManager;
import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.client.ResourceAccessException;

/**
 * Testes de {@link IssueInvoice}. Nenhuma chamada real à Focus NFe: o {@link FocusNfeApiClient} é
 * mock. Nasceu como caracterização da Etapa 0; na Etapa 1 a emissão passou a T1 / HTTP / T2 e os
 * testes que descreviam o comportamento antigo foram INVERTIDOS de propósito (marcados "ETAPA 1"),
 * os demais (payload, rejeição, reconciliação positiva, duplicidade) continuam valendo como
 * estavam.
 */
@ExtendWith(MockitoExtension.class)
class IssueInvoiceCharacterizationTest {

  private static final long ID = 1L;
  private static final long OP_ID = 77L;

  @Mock ClientService clientService;
  @Mock CombinedScoreService combinedScoreService;
  @Mock Recipient recipientService;
  @Mock InvoiceItem invoiceItemService;
  @Mock InvoicePayload invoicePayloadService;
  @Mock FocusNfeApiClient focusNfeApiClient;
  @Mock FiscalNoteXmlStorageService fiscalNoteXmlStorageService;

  @Mock ExternalOperationService operations;

  IssueInvoice issueInvoice;
  RecordingTransactionManager transactionManager;

  private CombinedScore combinedScore;
  private Client client;

  @BeforeEach
  void setUp() {
    transactionManager = new RecordingTransactionManager();
    issueInvoice =
        new IssueInvoice(
            clientService,
            combinedScoreService,
            recipientService,
            invoiceItemService,
            invoicePayloadService,
            focusNfeApiClient,
            fiscalNoteXmlStorageService,
            operations,
            new TransactionTemplate(transactionManager));
    ExternalOperation op = ExternalOperation.start(ExternalOperationType.NFE_ISSUE, ID, "ref");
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
            .confirmedAt(LocalDate.of(2026, 3, 2))
            .groupedProducts(new ArrayList<>())
            .build();
    combinedScore.abrir();
    client = Client.builder().id(10L).clientName("ACME LTDA").build();
  }

  /** Stubs do caminho feliz até o POST à Focus NFe (lenient: nem todo teste chega até o fim). */
  private void stubCaminhoAteOEnvio() {
    org.mockito.Mockito.lenient()
        .when(combinedScoreService.findByIdForUpdate(ID))
        .thenReturn(combinedScore);
    org.mockito.Mockito.lenient().when(clientService.findById(10L)).thenReturn(client);
    RecipientRequest recipient =
        new RecipientRequest(
            "12345678000190",
            null,
            "ACME LTDA",
            null,
            null,
            null,
            new AddressRequest(
                "Rua A", "1", null, "Centro", "BH", "MG", "30000000", null, null, null),
            null,
            1);
    org.mockito.Mockito.lenient()
        .when(recipientService.createRecipientRequest(10L))
        .thenReturn(recipient);
    org.mockito.Mockito.lenient()
        .when(invoiceItemService.createItems(any(), eq("MG")))
        .thenReturn(List.of());
    org.mockito.Mockito.lenient()
        .when(invoicePayloadService.buildFocusNfePayload(any(), anyString()))
        .thenReturn("{payload}");
  }

  // ---------------------------------------------------------------------------------------------
  // Emissão bem-sucedida
  // ---------------------------------------------------------------------------------------------

  @Test
  @DisplayName(
      "Sucesso: registra a NF no agrupamento com a ref DEVOLVIDA pela Focus e dispara o XML")
  void emissaoBemSucedida() {
    stubCaminhoAteOEnvio();
    when(focusNfeApiClient.sendRequest(anyString(), eq("{payload}")))
        .thenReturn("{\"ref\":\"ref-focus\",\"status\":\"processando_autorizacao\"}");

    InvoiceResponse resposta = issueInvoice.issueInvoice(ID, "");

    assertThat(resposta.ref()).isEqualTo("ref-focus");
    assertThat(resposta.status()).isEqualTo("processando_autorizacao");
    assertThat(combinedScore.isHasInvoice()).isTrue();
    assertThat(combinedScore.getInvoiceRef()).isEqualTo("ref-focus");
    verify(combinedScoreService).save(combinedScore);
    verify(fiscalNoteXmlStorageService).triggerSaveAfterIssuance("ref-focus");
  }

  @Test
  @DisplayName(
      "A ref enviada à Focus é um UUID gerado localmente ANTES do POST (base da idempotência)")
  void refEnviadaEhUuidGeradoLocalmente() {
    stubCaminhoAteOEnvio();
    ArgumentCaptor<String> refEnviada = ArgumentCaptor.forClass(String.class);
    when(focusNfeApiClient.sendRequest(refEnviada.capture(), anyString()))
        .thenReturn("{\"ref\":\"x\",\"status\":\"processando_autorizacao\"}");

    issueInvoice.issueInvoice(ID, "");

    assertThat(java.util.UUID.fromString(refEnviada.getValue())).isNotNull();
    ArgumentCaptor<String> refDoPayload = ArgumentCaptor.forClass(String.class);
    verify(invoicePayloadService).buildFocusNfePayload(any(), refDoPayload.capture());
    assertThat(refDoPayload.getValue()).isEqualTo(refEnviada.getValue());
  }

  @Test
  @DisplayName(
      "ETAPA 1: T1 (lock + operação registrada) comita ANTES do POST; T2 só depois; lock não é retido no HTTP")
  void t1ComitaAntesDoPostET2Depois() {
    stubCaminhoAteOEnvio();
    java.util.concurrent.atomic.AtomicReference<List<String>> eventosNoHttp =
        new java.util.concurrent.atomic.AtomicReference<>();
    when(focusNfeApiClient.sendRequest(anyString(), anyString()))
        .thenAnswer(
            inv -> {
              eventosNoHttp.set(List.copyOf(transactionManager.events()));
              return "{\"ref\":\"r\",\"status\":\"processando_autorizacao\"}";
            });

    issueInvoice.issueInvoice(ID, "");

    assertThat(eventosNoHttp.get()).containsExactly("BEGIN", "COMMIT");
    assertThat(transactionManager.events()).containsExactly("BEGIN", "COMMIT", "BEGIN", "COMMIT");
    InOrder ordem = inOrder(combinedScoreService, operations, focusNfeApiClient);
    ordem.verify(combinedScoreService).findByIdForUpdate(ID);
    ordem.verify(operations).begin(eq(ExternalOperationType.NFE_ISSUE), eq(ID), anyString());
    ordem.verify(focusNfeApiClient).sendRequest(anyString(), anyString());
    ordem.verify(operations).markSucceeded(OP_ID);
  }

  @Test
  @DisplayName(
      "ETAPA 1: a ref registrada na operação é a MESMA enviada no POST (chave de correlação persistida)")
  void operacaoRegistraARefEnviadaNoPost() {
    stubCaminhoAteOEnvio();
    when(focusNfeApiClient.sendRequest(anyString(), anyString()))
        .thenReturn("{\"ref\":\"r\",\"status\":\"processando_autorizacao\"}");
    ArgumentCaptor<String> refOperacao = ArgumentCaptor.forClass(String.class);
    ArgumentCaptor<String> refPost = ArgumentCaptor.forClass(String.class);

    issueInvoice.issueInvoice(ID, "");

    verify(operations).begin(eq(ExternalOperationType.NFE_ISSUE), eq(ID), refOperacao.capture());
    verify(focusNfeApiClient).sendRequest(refPost.capture(), anyString());
    assertThat(refOperacao.getValue()).isEqualTo(refPost.getValue());
  }

  @Test
  @DisplayName(
      "ETAPA 1: emissão em andamento (operação aberta) bloqueia nova emissão sem tocar a Focus")
  void operacaoAbertaBloqueiaNovaEmissao() {
    when(combinedScoreService.findByIdForUpdate(ID)).thenReturn(combinedScore);
    ExternalOperation aberta =
        ExternalOperation.start(ExternalOperationType.NFE_ISSUE, ID, "ref-em-andamento");
    when(operations.findOpen(ID, ExternalOperationType.NFE_ISSUE)).thenReturn(Optional.of(aberta));

    assertThatThrownBy(() -> issueInvoice.issueInvoice(ID, ""))
        .isInstanceOf(InvoiceException.class)
        .hasMessageContaining("emissão de nota fiscal em andamento")
        .hasMessageContaining("ref-em-andamento");

    verify(focusNfeApiClient, never()).sendRequest(anyString(), anyString());
    verify(operations, never()).begin(any(), any(), anyString());
  }

  @Test
  @DisplayName(
      "ETAPA 1: issueInvoice não é @Transactional (nem jakarta nem Spring); transações são explícitas")
  void issueInvoiceNaoEhTransacional() throws Exception {
    Method m = IssueInvoice.class.getMethod("issueInvoice", Long.class, String.class);
    assertThat(m.isAnnotationPresent(jakarta.transaction.Transactional.class)).isFalse();
    assertThat(
            m.isAnnotationPresent(org.springframework.transaction.annotation.Transactional.class))
        .isFalse();
  }

  // ---------------------------------------------------------------------------------------------
  // Dados enviados
  // ---------------------------------------------------------------------------------------------

  @Test
  void requisicaoUsaNaturezaTextoPadraoEDataDaConfirmacao() {
    stubCaminhoAteOEnvio();
    when(focusNfeApiClient.sendRequest(anyString(), anyString()))
        .thenReturn("{\"ref\":\"r\",\"status\":\"processando_autorizacao\"}");
    ArgumentCaptor<IssueInvoiceRequest> captor = ArgumentCaptor.forClass(IssueInvoiceRequest.class);

    issueInvoice.issueInvoice(ID, "ignorado para clientes sem template");

    verify(invoicePayloadService).buildFocusNfePayload(captor.capture(), anyString());
    IssueInvoiceRequest req = captor.getValue();
    assertThat(req.combinedScoreId()).isEqualTo(ID);
    assertThat(req.naturezaOperacao()).isEqualTo("Venda de Produtos Hortifrutigranjeiros");
    assertThat(req.informacoesAdicionaisContribuinte())
        .isEqualTo("Venda de produtos hortifrutigranjeiros frescos");
    // data = confirmedAt + hora atual em São Paulo, formato ISO com offset
    assertThat(req.dataEmissao()).startsWith("2026-03-02T").endsWith("-03:00");
  }

  @Test
  @DisplayName(
      "Cliente LLINEA + dados adicionais: o texto da NF usa o template (regra por primeiro nome)")
  void clienteComTemplateDeTextoUsaDadosAdicionais() {
    client.setClientName("LLINEA INDUSTRIA");
    stubCaminhoAteOEnvio();
    when(focusNfeApiClient.sendRequest(anyString(), anyString()))
        .thenReturn("{\"ref\":\"r\",\"status\":\"processando_autorizacao\"}");
    ArgumentCaptor<IssueInvoiceRequest> captor = ArgumentCaptor.forClass(IssueInvoiceRequest.class);

    issueInvoice.issueInvoice(ID, "AF 10, AF 11");

    verify(invoicePayloadService).buildFocusNfePayload(captor.capture(), anyString());
    assertThat(captor.getValue().informacoesAdicionaisContribuinte())
        .isEqualTo("Numerações AF: AF 10, AF 11");
  }

  @Test
  @DisplayName("Cliente LLINEA sem dados adicionais: volta ao texto padrão")
  void clienteComTemplateSemDadosUsaTextoPadrao() {
    client.setClientName("LLINEA INDUSTRIA");
    stubCaminhoAteOEnvio();
    when(focusNfeApiClient.sendRequest(anyString(), anyString()))
        .thenReturn("{\"ref\":\"r\",\"status\":\"processando_autorizacao\"}");
    ArgumentCaptor<IssueInvoiceRequest> captor = ArgumentCaptor.forClass(IssueInvoiceRequest.class);

    issueInvoice.issueInvoice(ID, "");

    verify(invoicePayloadService).buildFocusNfePayload(captor.capture(), anyString());
    assertThat(captor.getValue().informacoesAdicionaisContribuinte())
        .isEqualTo("Venda de produtos hortifrutigranjeiros frescos");
  }

  // ---------------------------------------------------------------------------------------------
  // Duplicidade / repetição
  // ---------------------------------------------------------------------------------------------

  @Test
  @DisplayName("Repetição: agrupamento que já tem NF é recusado sem tocar a Focus NFe")
  void segundaEmissaoEhBloqueada() {
    combinedScore.registrarNota("ref-antiga");
    when(combinedScoreService.findByIdForUpdate(ID)).thenReturn(combinedScore);

    assertThatThrownBy(() -> issueInvoice.issueInvoice(ID, ""))
        .isInstanceOf(InvoiceException.class)
        .hasMessage("Nota fiscal já foi emitida para este agrupamento (id 1).");

    verify(focusNfeApiClient, never()).sendRequest(anyString(), anyString());
    verify(combinedScoreService, never()).save(any());
  }

  // ---------------------------------------------------------------------------------------------
  // Rejeição síncrona pela Sefaz
  // ---------------------------------------------------------------------------------------------

  @Test
  @DisplayName(
      "Rejeição síncrona com mensagem_sefaz: lança erro com o texto da Sefaz e NÃO registra a NF")
  void rejeicaoSincronaComMensagemDaSefaz() {
    stubCaminhoAteOEnvio();
    when(focusNfeApiClient.sendRequest(anyString(), anyString()))
        .thenReturn(
            "{\"ref\":\"r\",\"status\":\"erro_autorizacao\",\"mensagem_sefaz\":\"Rejeicao 539\"}");

    assertThatThrownBy(() -> issueInvoice.issueInvoice(ID, ""))
        .isInstanceOf(InvoiceException.class)
        .hasMessage("A Sefaz rejeitou a nota fiscal: Rejeicao 539");

    assertThat(combinedScore.isHasInvoice()).isFalse();
    verify(combinedScoreService, never()).save(any());
    verify(fiscalNoteXmlStorageService, never()).triggerSaveAfterIssuance(anyString());
    verify(operations).markFailed(eq(OP_ID), org.mockito.ArgumentMatchers.contains("Rejeicao 539"));
  }

  @Test
  @DisplayName("Rejeição síncrona sem mensagem: texto genérico com o status")
  void rejeicaoSincronaSemMensagem() {
    stubCaminhoAteOEnvio();
    when(focusNfeApiClient.sendRequest(anyString(), anyString()))
        .thenReturn("{\"ref\":\"r\",\"status\":\"denegado\"}");

    assertThatThrownBy(() -> issueInvoice.issueInvoice(ID, ""))
        .isInstanceOf(InvoiceException.class)
        .hasMessage("A nota fiscal não foi autorizada pela Sefaz (status: denegado).");
  }

  @Test
  @DisplayName(
      "Status que contenham erro/denegado/cancelado/rejeitado (em qualquer caixa) são rejeição")
  void statusDeRejeicaoReconhecidosPorSubstring() {
    for (String status : List.of("ERRO_AUTORIZACAO", "Denegado", "cancelado", "nota_rejeitada_x")) {
      org.mockito.Mockito.reset(focusNfeApiClient, combinedScoreService);
      combinedScore =
          CombinedScore.builder()
              .id(ID)
              .clientId(10L)
              .totalValue(BigDecimal.TEN)
              .confirmedAt(LocalDate.of(2026, 3, 2))
              .groupedProducts(new ArrayList<>())
              .build();
      combinedScore.abrir();
      stubCaminhoAteOEnvio();
      org.mockito.Mockito.lenient()
          .when(focusNfeApiClient.sendRequest(anyString(), anyString()))
          .thenReturn("{\"ref\":\"r\",\"status\":\"" + status + "\"}");

      // "nota_rejeitada_x" NÃO contém "rejeitado" -> não é rejeição (substring exata)
      if (status.equals("nota_rejeitada_x")) {
        assertThat(issueInvoice.issueInvoice(ID, "").status()).isEqualTo(status);
      } else {
        assertThatThrownBy(() -> issueInvoice.issueInvoice(ID, ""))
            .as("status %s", status)
            .isInstanceOf(InvoiceException.class);
      }
    }
  }

  // ---------------------------------------------------------------------------------------------
  // Timeout / falha de comunicação + reconciliação
  // ---------------------------------------------------------------------------------------------

  @Test
  @DisplayName("Timeout no POST + Focus reconhece a ref: trata como emitida (evita duplicidade)")
  void timeoutComReconciliacaoPositivaTrataComoEmitida() {
    stubCaminhoAteOEnvio();
    when(focusNfeApiClient.sendRequest(anyString(), anyString()))
        .thenThrow(
            new InvoiceException(
                "Erro ao comunicar com a Focus NFe: timeout",
                new ResourceAccessException("timeout")));
    when(focusNfeApiClient.sendGetRequest(anyString(), eq(1)))
        .thenReturn("{\"ref\":\"ref-conciliada\",\"status\":\"autorizado\"}");

    InvoiceResponse resposta = issueInvoice.issueInvoice(ID, "");

    assertThat(resposta.ref()).isEqualTo("ref-conciliada");
    assertThat(resposta.status()).isEqualTo("autorizado");
    assertThat(combinedScore.isHasInvoice()).isTrue();
    assertThat(combinedScore.getInvoiceRef()).isEqualTo("ref-conciliada");

    // a consulta de reconciliação usa a MESMA ref gerada para o POST
    ArgumentCaptor<String> refPost = ArgumentCaptor.forClass(String.class);
    ArgumentCaptor<String> refGet = ArgumentCaptor.forClass(String.class);
    verify(focusNfeApiClient).sendRequest(refPost.capture(), anyString());
    verify(focusNfeApiClient).sendGetRequest(refGet.capture(), anyInt());
    assertThat(refGet.getValue()).isEqualTo(refPost.getValue());
  }

  @Test
  @DisplayName(
      "CONTRATO Focus: reenvio devolve 422 already_processed/pending_operation (nota já existe) => a reconciliação por GET a trata como emitida; NUNCA como falha")
  void reenvioComRefJaProcessadaEhReconciliadoComoEmitido() {
    stubCaminhoAteOEnvio();
    when(focusNfeApiClient.sendRequest(anyString(), anyString()))
        .thenThrow(
            new InvoiceException(
                "Erro ao comunicar com a Focus NFe: A nota fiscal já foi autorizada.",
                org.springframework.web.client.HttpClientErrorException.create(
                    org.springframework.http.HttpStatus.UNPROCESSABLE_ENTITY,
                    "x",
                    null,
                    "{\"codigo\":\"already_processed\"}".getBytes(),
                    null)));
    when(focusNfeApiClient.sendGetRequest(anyString(), eq(1)))
        .thenReturn("{\"ref\":\"ref-x\",\"status\":\"autorizado\"}");

    InvoiceResponse resposta = issueInvoice.issueInvoice(ID, "");

    assertThat(resposta.status()).isEqualTo("autorizado");
    assertThat(combinedScore.isHasInvoice()).isTrue();
    verify(operations).markSucceeded(OP_ID);
    verify(operations, never()).markFailed(anyLong(), anyString());
  }

  @Test
  @DisplayName("Timeout no POST + reconciliação indisponível: erro ao usuário, nada registrado")
  void timeoutComReconciliacaoFalhaReportaErroOriginal() {
    stubCaminhoAteOEnvio();
    when(focusNfeApiClient.sendRequest(anyString(), anyString()))
        .thenThrow(new InvoiceException("Erro ao comunicar com a Focus NFe: timeout"));
    when(focusNfeApiClient.sendGetRequest(anyString(), anyInt()))
        .thenThrow(new InvoiceException("Erro ao consultar a NFe"));

    assertThatThrownBy(() -> issueInvoice.issueInvoice(ID, ""))
        .isInstanceOf(InvoiceException.class)
        .hasMessageStartingWith(
            "Erro ao emitir nota fiscal: Erro ao comunicar com a Focus NFe: timeout")
        .hasMessageContaining("resultado na Focus NFe é incerto");

    assertThat(combinedScore.isHasInvoice()).isFalse();
    verify(combinedScoreService, never()).save(any());
    // ETAPA 1: desfecho incerto => a operação fica UNKNOWN (bloqueia reemissão até a conciliação)
    verify(operations).markUnknown(eq(OP_ID), anyString());
    verify(operations, never()).markFailed(anyLong(), anyString());
  }

  @Test
  @DisplayName(
      "ETAPA 1: timeout no POST + Focus responde 404 para a ref: comprovadamente não emitida => FAILED")
  void timeoutComRefInexistenteNaFocusLiberaNovaEmissao() {
    stubCaminhoAteOEnvio();
    when(focusNfeApiClient.sendRequest(anyString(), anyString()))
        .thenThrow(new InvoiceException("timeout", new ResourceAccessException("timeout")));
    when(focusNfeApiClient.sendGetRequest(anyString(), anyInt()))
        .thenThrow(
            new InvoiceException(
                "Erro ao consultar a NFe",
                org.springframework.web.client.HttpClientErrorException.create(
                    org.springframework.http.HttpStatus.NOT_FOUND, "nf", null, null, null)));

    assertThatThrownBy(() -> issueInvoice.issueInvoice(ID, ""))
        .isInstanceOf(InvoiceException.class)
        .hasMessageStartingWith("Erro ao emitir nota fiscal:")
        .hasMessageNotContaining("incerto");

    verify(operations).markFailed(eq(OP_ID), anyString());
    verify(operations, never()).markUnknown(anyLong(), anyString());
  }

  @Test
  @DisplayName(
      "Timeout no POST + Focus responde sem status: reconciliação não confirma, erro original")
  void timeoutComReconciliacaoSemStatus() {
    stubCaminhoAteOEnvio();
    when(focusNfeApiClient.sendRequest(anyString(), anyString()))
        .thenThrow(new InvoiceException("timeout"));
    when(focusNfeApiClient.sendGetRequest(anyString(), anyInt())).thenReturn("{\"ref\":\"r\"}");

    assertThatThrownBy(() -> issueInvoice.issueInvoice(ID, ""))
        .isInstanceOf(InvoiceException.class)
        .hasMessageStartingWith("Erro ao emitir nota fiscal:");
    verify(combinedScoreService, never()).save(any());
  }

  @Test
  @DisplayName(
      "ETAPA 1 (H-08 invertido): falha ANTES do POST não consulta a Focus nem registra operação")
  void falhaAntesDoPostNaoReconcilia() {
    org.mockito.Mockito.lenient()
        .when(combinedScoreService.findByIdForUpdate(ID))
        .thenReturn(combinedScore);
    when(clientService.findById(10L)).thenThrow(new IllegalStateException("cliente quebrado"));

    assertThatThrownBy(() -> issueInvoice.issueInvoice(ID, ""))
        .isInstanceOf(InvoiceException.class)
        .hasMessage("Erro ao emitir nota fiscal: cliente quebrado");

    // nada foi enviado, então não há ref para consultar nem operação a conciliar
    verify(focusNfeApiClient, never()).sendGetRequest(anyString(), anyInt());
    verify(focusNfeApiClient, never()).sendRequest(anyString(), anyString());
    verify(operations, never()).begin(any(), any(), anyString());
    assertThat(transactionManager.events()).containsExactly("BEGIN", "ROLLBACK");
  }

  // ---------------------------------------------------------------------------------------------
  // Falhas pós-aceite da Focus
  // ---------------------------------------------------------------------------------------------

  @Test
  @DisplayName("Falha ao registrar localmente após a Focus aceitar: mensagem manda NÃO reemitir")
  void falhaAoRegistrarLocalmenteOrientaReconciliacaoManual() {
    stubCaminhoAteOEnvio();
    when(focusNfeApiClient.sendRequest(anyString(), anyString()))
        .thenReturn("{\"ref\":\"ref-focus\",\"status\":\"processando_autorizacao\"}");
    when(combinedScoreService.save(any())).thenThrow(new IllegalStateException("db down"));

    assertThatThrownBy(() -> issueInvoice.issueInvoice(ID, ""))
        .isInstanceOf(InvoiceException.class)
        .hasMessageContaining("A nota fiscal FOI emitida com sucesso (ref=ref-focus)")
        .hasMessageContaining("NÃO gere uma nova nota");
    verify(fiscalNoteXmlStorageService, never()).triggerSaveAfterIssuance(anyString());
    // ETAPA 1: a operação não se perde — fica EXTERNAL_CONFIRMED para a conciliação concluir
    verify(operations).markExternalConfirmed(eq(OP_ID), anyString());
    verify(operations, never()).markSucceeded(anyLong());
  }

  @Test
  @DisplayName("Falha ao disparar o salvamento do XML não afeta o resultado da emissão")
  void falhaNoDisparoDoXmlEhIgnorada() {
    stubCaminhoAteOEnvio();
    when(focusNfeApiClient.sendRequest(anyString(), anyString()))
        .thenReturn("{\"ref\":\"ref-focus\",\"status\":\"processando_autorizacao\"}");
    doThrow(new IllegalStateException("r2 fora"))
        .when(fiscalNoteXmlStorageService)
        .triggerSaveAfterIssuance("ref-focus");

    InvoiceResponse resposta = issueInvoice.issueInvoice(ID, "");

    assertThat(resposta.ref()).isEqualTo("ref-focus");
    assertThat(combinedScore.isHasInvoice()).isTrue();
  }

  @Test
  @DisplayName(
      "Agrupamento inexistente: a exceção vem do findByIdForUpdate, antes de qualquer HTTP")
  void agrupamentoInexistente() {
    when(combinedScoreService.findByIdForUpdate(ID))
        .thenThrow(
            new com.hortifruti.sl.hortifruti.exception.purchase.CombinedScoreException(
                "não encontrado"));

    assertThatThrownBy(() -> issueInvoice.issueInvoice(ID, ""))
        .isInstanceOf(com.hortifruti.sl.hortifruti.exception.purchase.CombinedScoreException.class);
    verify(focusNfeApiClient, never()).sendRequest(anyString(), anyString());
  }
}
