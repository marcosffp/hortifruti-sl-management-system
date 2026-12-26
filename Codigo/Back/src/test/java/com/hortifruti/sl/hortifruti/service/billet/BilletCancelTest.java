package com.hortifruti.sl.hortifruti.service.billet;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hortifruti.sl.hortifruti.exception.billet.BilletException;
import com.hortifruti.sl.hortifruti.integration.sicoob.BilletHttpClient;
import com.hortifruti.sl.hortifruti.model.operation.ExternalOperation;
import com.hortifruti.sl.hortifruti.model.operation.ExternalOperationType;
import com.hortifruti.sl.hortifruti.model.purchase.CombinedScore;
import com.hortifruti.sl.hortifruti.service.operation.ExternalOperationService;
import com.hortifruti.sl.hortifruti.service.purchase.combinedscore.CombinedScoreService;
import java.io.IOException;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.client.HttpClientErrorException;

/** Baixa de boleto (Etapa 1): operação registrada, desfecho por fatos, local por id (AUD-004). */
class BilletCancelTest {

  private static final long OP_ID = 71L;

  CombinedScoreService scores = mock(CombinedScoreService.class);
  BilletHttpClient http = mock(BilletHttpClient.class);
  BilletConstants constants = mock(BilletConstants.class);
  BilletValidation validation = mock(BilletValidation.class);
  BilletInfoCombinedAndClient info = mock(BilletInfoCombinedAndClient.class);
  BilletFileStorageService files = mock(BilletFileStorageService.class);
  ExternalOperationService operations = mock(ExternalOperationService.class);
  BilletCancel cancel;
  CombinedScore score;

  @BeforeEach
  void setUp() {
    cancel = new BilletCancel(scores, http, constants, validation, info, files, operations);
    when(constants.getBASE_URL()).thenReturn("/b/");
    when(constants.getClientNumber()).thenReturn(1);
    when(constants.getMODALITY_CODE()).thenReturn(1);
    score = CombinedScore.builder().id(7L).clientId(10L).totalValue(BigDecimal.TEN).build();
    score.abrir();
    score.registrarBoleto("NN-7", "SN-7");
    when(info.findCombinedScoreById(7L)).thenReturn(score);
    ExternalOperation op = ExternalOperation.start(ExternalOperationType.BILLET_CANCEL, 7L, "NN-7");
    ReflectionTestUtils.setField(op, "id", OP_ID);
    when(operations.begin(eq(ExternalOperationType.BILLET_CANCEL), any(), anyString()))
        .thenReturn(op);
  }

  @Test
  @DisplayName("204: operação registrada ANTES do POST; local atualizado POR ID; SUCCEEDED")
  void baixaConfirmada() throws Exception {
    when(http.postCancel(anyString(), any())).thenReturn(null);

    BilletCancelResult r = cancel.cancelBillet(7L);

    assertThat(r.outcome()).isEqualTo(BilletCancelResult.Outcome.BAIXADO);
    InOrder ordem = inOrder(operations, http, scores);
    ordem.verify(operations).begin(ExternalOperationType.BILLET_CANCEL, 7L, "NN-7");
    ordem.verify(http).postCancel(eq("/b/boletos/NN-7/baixar"), any());
    ordem.verify(scores).registerBilletCancellationById(7L);
    ordem.verify(operations).markSucceeded(OP_ID);
    // AUD-004: nunca mais por yourNumber (que atingia outros agrupamentos, inclusive PAGO)
    verify(scores, never()).updateStatusAfterBilletCancellation(anyString());
    verify(files).cancelBilletFileAfterCommit(7L);
  }

  @Test
  @DisplayName(
      "Falha parcial: Sicoob baixou mas o local falhou => EXTERNAL_CONFIRMED e o usuário recebe sucesso")
  void baixouMasLocalFalhou() throws Exception {
    when(http.postCancel(anyString(), any())).thenReturn(null);
    doThrow(new IllegalStateException("db caiu")).when(scores).registerBilletCancellationById(7L);

    BilletCancelResult r = cancel.cancelBillet(7L); // antes: exceção "Erro inesperado"

    assertThat(r.outcome()).isEqualTo(BilletCancelResult.Outcome.BAIXADO);
    verify(operations).markExternalConfirmed(eq(OP_ID), anyString());
    verify(operations, never()).markSucceeded(anyLong());
  }

  @Test
  @DisplayName("Timeout: resultado INCERTO => UNKNOWN, mensagem manda conferir, local intocado")
  void timeoutFicaIncerto() throws Exception {
    when(http.postCancel(anyString(), any())).thenThrow(new IOException("Read timed out"));

    assertThatThrownBy(() -> cancel.cancelBillet(7L))
        .isInstanceOf(BilletException.class)
        .hasMessageContaining("incerto");

    verify(operations).markUnknown(eq(OP_ID), anyString());
    verify(scores, never()).registerBilletCancellationById(anyLong());
  }

  @Test
  @DisplayName(
      "409 'em processo de baixa/liquidação': mantém o 409 ao usuário e deixa a conciliação decidir (UNKNOWN)")
  void conflitoVaiParaConciliacao() throws Exception {
    HttpClientErrorException.BadRequest bad =
        (HttpClientErrorException.BadRequest)
            HttpClientErrorException.create(
                HttpStatus.BAD_REQUEST,
                "x",
                null,
                "Título em processo de baixa/liquidação".getBytes(),
                null);
    when(http.postCancel(anyString(), any())).thenThrow(new BilletException("erro", bad));

    BilletCancelResult r = cancel.cancelBillet(7L);

    assertThat(r.outcome())
        .isEqualTo(BilletCancelResult.Outcome.EM_PROCESSO_DE_BAIXA_OU_LIQUIDACAO);
    verify(operations).markUnknown(eq(OP_ID), anyString());
    verify(scores, never()).registerBilletCancellationById(anyLong());
  }

  @Test
  @DisplayName("2xx com corpo (inesperado): mantém a resposta, não toca o local e pede conciliação")
  void respostaComCorpo() throws Exception {
    when(http.postCancel(anyString(), any())).thenReturn(new ObjectMapper().readTree("{\"a\":1}"));

    BilletCancelResult r = cancel.cancelBillet(7L);

    assertThat(r.outcome()).isEqualTo(BilletCancelResult.Outcome.BAIXA_ACEITA_COM_CORPO);
    verify(operations).markExternalConfirmed(eq(OP_ID), anyString());
    verify(scores, never()).registerBilletCancellationById(anyLong());
  }

  @Test
  @DisplayName(
      "Baixa avulsa por nosso número: acha agrupamentos pelo nosso número (único) e baixa cada um POR ID")
  void baixaAvulsaPorNumero() throws Exception {
    when(http.postCancel(anyString(), any())).thenReturn(null);
    when(scores.findAllByOurNumberSicoob("NN-9"))
        .thenReturn(List.of(CombinedScore.builder().id(9L).build()));
    when(operations.begin(eq(ExternalOperationType.BILLET_CANCEL), eq(null), eq("NN-9")))
        .thenReturn(ExternalOperation.start(ExternalOperationType.BILLET_CANCEL, null, "NN-9"));

    cancel.cancelBilletByNumber(" NN-9 ");

    verify(scores).registerBilletCancellationById(9L);
    verify(scores, never()).updateStatusAfterBilletCancellation(anyString());
  }

  @Test
  @DisplayName("Baixa avulsa sem agrupamento local: sucesso (esperado, é boleto legado)")
  void baixaAvulsaSemLocal() throws Exception {
    when(http.postCancel(anyString(), any())).thenReturn(null);
    when(scores.findAllByOurNumberSicoob("NN-9")).thenReturn(List.of());
    when(operations.begin(eq(ExternalOperationType.BILLET_CANCEL), eq(null), eq("NN-9")))
        .thenReturn(ExternalOperation.start(ExternalOperationType.BILLET_CANCEL, null, "NN-9"));

    assertThat(cancel.cancelBilletByNumber("NN-9").outcome())
        .isEqualTo(BilletCancelResult.Outcome.BAIXADO);
  }

  @Test
  @DisplayName("Nosso número em branco: erro de validação, nenhuma operação nem HTTP")
  void numeroEmBranco() throws Exception {
    assertThatThrownBy(() -> cancel.cancelBilletByNumber("  ")).isInstanceOf(BilletException.class);
    verify(operations, never()).begin(any(), any(), anyString());
    verify(http, never()).postCancel(anyString(), any());
  }
}
