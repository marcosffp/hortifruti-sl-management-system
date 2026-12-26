package com.hortifruti.sl.hortifruti.service.purchase.combinedscore;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.hortifruti.sl.hortifruti.dto.purchase.combinedscore.CombinedScoreRequest;
import com.hortifruti.sl.hortifruti.exception.purchase.CombinedScoreException;
import com.hortifruti.sl.hortifruti.exception.purchase.PurchaseException;
import com.hortifruti.sl.hortifruti.mapper.purchase.CombinedScoreMapper;
import com.hortifruti.sl.hortifruti.model.purchase.Client;
import com.hortifruti.sl.hortifruti.model.purchase.CombinedScore;
import com.hortifruti.sl.hortifruti.model.purchase.GroupedProduct;
import com.hortifruti.sl.hortifruti.model.purchase.Purchase;
import com.hortifruti.sl.hortifruti.model.purchase.Status;
import com.hortifruti.sl.hortifruti.repository.purchase.ClientRepository;
import com.hortifruti.sl.hortifruti.repository.purchase.CombinedScoreRepository;
import com.hortifruti.sl.hortifruti.repository.purchase.GroupedProductRepository;
import com.hortifruti.sl.hortifruti.repository.purchase.PurchaseRepository;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/**
 * TESTE DE CARACTERIZAÇÃO (Etapa 0) do agregado {@link CombinedScore} e das regras de transição de
 * {@link CombinedScoreService}. Complementa {@code CombinedScoreDomainTest} (que cobre os caminhos
 * principais); aqui ficam as transições laterais, as ausências de guarda e a escrita em lote por
 * {@code yourNumber}. Itens marcados "AMBÍGUO" precisam de decisão do negócio antes da Etapa 1.
 */
@ExtendWith(MockitoExtension.class)
class CombinedScoreCharacterizationTest {

  private static CombinedScore novo() {
    CombinedScore cs =
        CombinedScore.builder().id(1L).clientId(10L).totalValue(BigDecimal.TEN).build();
    cs.abrir();
    return cs;
  }

  // =============================================================================================
  // Entidade
  // =============================================================================================

  @Nested
  class Entidade {

    @Test
    @DisplayName("registrarBoleto e registrarNota NÃO alteram o status (continua PENDENTE)")
    void registrarDocumentosNaoMudaStatus() {
      CombinedScore cs = novo();

      cs.registrarBoleto("NN-1", "SN-1");
      cs.registrarNota("ref-1");

      assertThat(cs.getStatus()).isEqualTo(Status.PENDENTE);
      assertThat(cs.isHasBillet()).isTrue();
      assertThat(cs.isHasInvoice()).isTrue();
      assertThat(cs.getOurNumberSicoob()).isEqualTo("NN-1");
      assertThat(cs.getYourNumber()).isEqualTo("SN-1");
      assertThat(cs.getInvoiceRef()).isEqualTo("ref-1");
    }

    @Test
    @DisplayName("Cancelar a nota sem boleto cancela o agrupamento inteiro")
    void cancelarNotaSemBoletoCancelaAgrupamento() {
      CombinedScore cs = novo();
      cs.registrarNota("ref-1");

      cs.registrarCancelamentoDaNota();

      assertThat(cs.getStatus()).isEqualTo(Status.CANCELADO);
      assertThat(cs.isHasInvoice()).isFalse();
    }

    @Test
    @DisplayName(
        "Cancelar o boleto NÃO limpa ourNumberSicoob/yourNumber (alimenta colisões, AUD-004)")
    void cancelarBoletoMantemNumerosDoBoleto() {
      CombinedScore cs = novo();
      cs.registrarBoleto("NN-1", "SN-1");

      cs.registrarCancelamentoDoBoleto();

      assertThat(cs.isHasBillet()).isFalse();
      assertThat(cs.getOurNumberSicoob()).isEqualTo("NN-1");
      assertThat(cs.getYourNumber()).isEqualTo("SN-1");
    }

    @Test
    @DisplayName("Cancelar a nota NÃO limpa invoiceRef (só descartarNotaRejeitada limpa)")
    void cancelarNotaMantemInvoiceRef() {
      CombinedScore cs = novo();
      cs.registrarNota("ref-1");

      cs.registrarCancelamentoDaNota();

      assertThat(cs.getInvoiceRef()).isEqualTo("ref-1");
    }

    @Test
    @DisplayName("AMBÍGUO: a entidade não impede PAGO a partir de CANCELADO")
    void entidadeNaoImpedeConfirmarPagamentoDeCancelado() {
      CombinedScore cs = novo();
      cs.cancelar("motivo");

      cs.confirmarPagamento();

      assertThat(cs.getStatus()).isEqualTo(Status.PAGO);
    }

    @Test
    @DisplayName("AMBÍGUO: aplicarStatus aceita qualquer transição (ex.: PAGO -> PENDENTE)")
    void aplicarStatusAceitaQualquerTransicao() {
      CombinedScore cs = novo();
      cs.confirmarPagamento();

      cs.aplicarStatus(Status.PENDENTE, "manual");

      assertThat(cs.getStatus()).isEqualTo(Status.PENDENTE);
    }

    @Test
    @DisplayName(
        "aplicarStatus(CANCELADO_NOTA_FISCAL) NÃO zera hasInvoice (assimetria com CANCELADO_BOLETO)")
    void aplicarStatusCanceladoNotaNaoZeraFlag() {
      CombinedScore cs = novo();
      cs.registrarNota("ref-1");

      cs.aplicarStatus(Status.CANCELADO_NOTA_FISCAL, "manual");

      assertThat(cs.getStatus()).isEqualTo(Status.CANCELADO_NOTA_FISCAL);
      assertThat(cs.isHasInvoice()).isTrue();
    }

    @Test
    void abrirReiniciaFlagsEDefineStatusPendente() {
      CombinedScore cs = novo();
      cs.registrarBoleto("NN", "SN");

      cs.abrir();

      assertThat(cs.isHasBillet()).isFalse();
      assertThat(cs.getStatus()).isEqualTo(Status.PENDENTE);
    }
  }

  // =============================================================================================
  // Serviço
  // =============================================================================================

  @Nested
  class Servico {

    @Mock CombinedScoreRepository combinedScoreRepository;
    @Mock CombinedScoreMapper combinedScoreMapper;
    @Mock ClientRepository clientRepository;
    @Mock PurchaseRepository purchaseRepository;
    @Mock GroupedProductService productGrouper;
    @Mock GroupedProductRepository productGrouperRepository;
    @Mock CombinedScorePhotoService combinedScorePhotoService;

    @InjectMocks CombinedScoreService service;

    @Test
    void confirmarPagamentoSemBoletoMarcaPago() {
      CombinedScore cs = novo();
      when(combinedScoreRepository.findById(1L)).thenReturn(Optional.of(cs));

      service.confirmPayment(1L);

      assertThat(cs.getStatus()).isEqualTo(Status.PAGO);
      verify(combinedScoreRepository).save(cs);
    }

    @Test
    void confirmarPagamentoComBoletoEhRecusado() {
      CombinedScore cs = novo();
      cs.registrarBoleto("NN", "SN");
      when(combinedScoreRepository.findById(1L)).thenReturn(Optional.of(cs));

      assertThatThrownBy(() -> service.confirmPayment(1L))
          .isInstanceOf(CombinedScoreException.class)
          .hasMessage("Não é possível confirmar o pagamento de um agrupamento com boleto.");
      verify(combinedScoreRepository, never()).save(any());
    }

    @Test
    @DisplayName(
        "AMBÍGUO: confirmar pagamento de agrupamento CANCELADO (sem boleto) é permitido pelo serviço")
    void confirmarPagamentoDeCanceladoEhPermitido() {
      CombinedScore cs = novo();
      cs.cancelar("motivo");
      when(combinedScoreRepository.findById(1L)).thenReturn(Optional.of(cs));

      service.confirmPayment(1L);

      assertThat(cs.getStatus()).isEqualTo(Status.PAGO);
    }

    @Test
    void confirmarPagamentoJaPagoEhRecusado() {
      CombinedScore cs = novo();
      cs.confirmarPagamento();
      when(combinedScoreRepository.findById(1L)).thenReturn(Optional.of(cs));

      assertThatThrownBy(() -> service.confirmPayment(1L))
          .isInstanceOf(CombinedScoreException.class)
          .hasMessage("O pagamento deste agrupamento já foi confirmado.");
    }

    @Test
    void confirmarPagamentoInexistenteLancaNaoEncontrado() {
      when(combinedScoreRepository.findById(99L)).thenReturn(Optional.empty());

      assertThatThrownBy(() -> service.confirmPayment(99L))
          .isInstanceOf(CombinedScoreException.class)
          .hasMessage("Agrupamento com o ID 99 não encontrado.");
    }

    @Test
    void cancelarPagamentoSemDocumentosCancela() {
      CombinedScore cs = novo();
      when(combinedScoreRepository.findById(1L)).thenReturn(Optional.of(cs));

      service.cancelPayment(1L);

      assertThat(cs.getStatus()).isEqualTo(Status.CANCELADO);
      verify(combinedScoreRepository).save(cs);
    }

    @Test
    void cancelarPagamentoComBoletoOuNotaEhRecusado() {
      CombinedScore comBoleto = novo();
      comBoleto.registrarBoleto("NN", "SN");
      when(combinedScoreRepository.findById(1L)).thenReturn(Optional.of(comBoleto));

      assertThatThrownBy(() -> service.cancelPayment(1L))
          .isInstanceOf(CombinedScoreException.class)
          .hasMessage(
              "Não é possível cancelar o pagamento enquanto o boleto ou a nota fiscal não forem"
                  + " resolvidos.");
    }

    @Test
    void cancelarPagamentoJaCanceladoEhRecusado() {
      CombinedScore cs = novo();
      cs.cancelar("x");
      when(combinedScoreRepository.findById(1L)).thenReturn(Optional.of(cs));

      assertThatThrownBy(() -> service.cancelPayment(1L))
          .isInstanceOf(CombinedScoreException.class)
          .hasMessage("O pagamento deste agrupamento já foi cancelado.");
    }

    @Test
    @DisplayName(
        "AUD-004: cancelar boleto por yourNumber altera TODOS os agrupamentos com o mesmo número,"
            + " inclusive PAGO")
    void cancelamentoDeBoletoAtingeTodosComMesmoYourNumber() {
      CombinedScore alvo = novo();
      alvo.registrarBoleto("NN-1", "SN-DUP");

      CombinedScore jaPago =
          CombinedScore.builder().id(2L).clientId(11L).totalValue(BigDecimal.ONE).build();
      jaPago.abrir();
      jaPago.registrarBoleto("NN-2", "SN-DUP");
      jaPago.aplicarStatus(Status.PAGO, "pago");

      when(combinedScoreRepository.findAllByYourNumber("SN-DUP")).thenReturn(List.of(alvo, jaPago));

      service.updateStatusAfterBilletCancellation("SN-DUP");

      assertThat(alvo.getStatus()).isEqualTo(Status.CANCELADO);
      // comportamento atual: o agrupamento PAGO também é revertido para CANCELADO
      assertThat(jaPago.getStatus()).isEqualTo(Status.CANCELADO);
      assertThat(jaPago.isHasBillet()).isFalse();
    }

    @Test
    void cancelarBoletoDeNumeroInexistenteLancaExcecao() {
      when(combinedScoreRepository.findAllByYourNumber("X")).thenReturn(List.of());

      assertThatThrownBy(() -> service.updateStatusAfterBilletCancellation("X"))
          .isInstanceOf(CombinedScoreException.class)
          .hasMessage("CombinedScore com o número X não encontrado.");
    }

    @Test
    void notaRejeitadaSemAgrupamentoNaoFazNada() {
      when(combinedScoreRepository.findByInvoiceRef("ref")).thenReturn(Optional.empty());

      service.clearInvoiceAfterRejection("ref");

      verify(combinedScoreRepository, never()).save(any());
    }

    @Test
    void cancelamentoDeNotaSemAgrupamentoLancaExcecao() {
      when(combinedScoreRepository.findByInvoiceRef("ref")).thenReturn(Optional.empty());

      assertThatThrownBy(() -> service.updateStatusAfterInvoiceCancellation("ref"))
          .isInstanceOf(CombinedScoreException.class);
    }

    // ---------------------------------------------------------------------------------------
    // Criação de agrupamento
    // ---------------------------------------------------------------------------------------

    private CombinedScoreRequest requisicao() {
      return new CombinedScoreRequest(
          10L,
          LocalDateTime.of(2026, 3, 1, 0, 0),
          LocalDateTime.of(2026, 3, 31, 23, 59),
          LocalDate.of(2026, 3, 2));
    }

    @Test
    void criarAgrupamentoComPeriodoInvertidoEhRecusado() {
      CombinedScoreRequest invertido =
          new CombinedScoreRequest(
              10L, LocalDateTime.of(2026, 3, 31, 0, 0), LocalDateTime.of(2026, 3, 1, 0, 0), null);

      assertThatThrownBy(() -> service.createCombinedScore(invertido))
          .isInstanceOf(PurchaseException.class)
          .hasMessage("Data final não pode ser anterior à data inicial.");
    }

    @Test
    void criarAgrupamentoSemComprasEhRecusado() {
      Client cliente = Client.builder().id(10L).clientName("ACME").build();
      when(clientRepository.findById(10L)).thenReturn(Optional.of(cliente));
      when(purchaseRepository.findByClientIdAndPurchaseDateBetween(anyLong(), any(), any()))
          .thenReturn(List.of());

      assertThatThrownBy(() -> service.createCombinedScore(requisicao()))
          .isInstanceOf(PurchaseException.class)
          .hasMessage("Nenhuma compra encontrada para o cliente no período especificado.");
    }

    @Test
    void criarAgrupamentoRecusaComprasJaAgrupadas() {
      Client cliente = Client.builder().id(10L).clientName("ACME").build();
      Purchase agrupada = Purchase.builder().id(5L).combinedScoreId(99L).build();
      when(clientRepository.findById(10L)).thenReturn(Optional.of(cliente));
      when(purchaseRepository.findByClientIdAndPurchaseDateBetween(anyLong(), any(), any()))
          .thenReturn(List.of(agrupada));

      assertThatThrownBy(() -> service.createCombinedScore(requisicao()))
          .isInstanceOf(PurchaseException.class)
          .hasMessageContaining("já pertencem a outro agrupamento");
      verify(combinedScoreRepository, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("Se o UPDATE condicional afeta menos linhas que o esperado, a criação é abortada")
    void criarAgrupamentoAbortaQuandoVinculoAtomicoFalha() {
      Client cliente =
          Client.builder().id(10L).clientName("ACME").document("12345678000190").build();
      Purchase compra = Purchase.builder().id(5L).build();
      GroupedProduct produto =
          GroupedProduct.builder().code("1").name("A").totalValue(new BigDecimal("30.00")).build();
      when(clientRepository.findById(10L)).thenReturn(Optional.of(cliente));
      when(purchaseRepository.findByClientIdAndPurchaseDateBetween(anyLong(), any(), any()))
          .thenReturn(List.of(compra));
      when(productGrouper.groupProducts(anyList(), org.mockito.ArgumentMatchers.anyBoolean()))
          .thenReturn(List.of(produto));
      when(combinedScoreRepository.saveAndFlush(any()))
          .thenAnswer(
              inv -> {
                CombinedScore cs = inv.getArgument(0);
                cs.setId(77L);
                return cs;
              });
      when(purchaseRepository.linkToCombinedScoreIfFree(anyLong(), anyList())).thenReturn(0);

      assertThatThrownBy(() -> service.createCombinedScore(requisicao()))
          .isInstanceOf(PurchaseException.class)
          .hasMessageContaining("alguma compra do período foi agrupada por outra operação");
      // falha ANTES de gerar o PDF de fotos
      verify(combinedScorePhotoService, never()).generatePhotosPdfIfNeededAfterCommit(anyLong());
    }

    @Test
    @DisplayName("Criação bem-sucedida: PENDENTE, total = soma dos itens, vencimento calculado")
    void criarAgrupamentoComSucesso() {
      Client cliente =
          Client.builder().id(10L).clientName("ACME").document("12345678000190").build();
      Purchase compra = Purchase.builder().id(5L).build();
      GroupedProduct p1 =
          GroupedProduct.builder().code("1").name("A").totalValue(new BigDecimal("30.00")).build();
      GroupedProduct p2 =
          GroupedProduct.builder().code("2").name("B").totalValue(new BigDecimal("12.50")).build();
      when(clientRepository.findById(10L)).thenReturn(Optional.of(cliente));
      when(purchaseRepository.findByClientIdAndPurchaseDateBetween(anyLong(), any(), any()))
          .thenReturn(List.of(compra));
      when(productGrouper.groupProducts(anyList(), org.mockito.ArgumentMatchers.anyBoolean()))
          .thenReturn(List.of(p1, p2));
      org.mockito.ArgumentCaptor<CombinedScore> captor =
          org.mockito.ArgumentCaptor.forClass(CombinedScore.class);
      when(combinedScoreRepository.saveAndFlush(captor.capture()))
          .thenAnswer(
              inv -> {
                CombinedScore cs = inv.getArgument(0);
                cs.setId(77L);
                return cs;
              });
      when(purchaseRepository.linkToCombinedScoreIfFree(77L, List.of(5L))).thenReturn(1);

      service.createCombinedScore(requisicao());

      CombinedScore salvo = captor.getValue();
      assertThat(salvo.getStatus()).isEqualTo(Status.PENDENTE);
      assertThat(salvo.getTotalValue()).isEqualByComparingTo("42.50");
      assertThat(salvo.getConfirmedAt()).isEqualTo(LocalDate.of(2026, 3, 2));
      // CNPJ sem regra específica ("ACME"): +15 dias -> 17/03/2026 (terça)
      assertThat(salvo.getDueDate()).isEqualTo(LocalDate.of(2026, 3, 17));
      assertThat(p1.getCombinedScore()).isSameAs(salvo);
      verify(combinedScorePhotoService).generatePhotosPdfIfNeededAfterCommit(77L);
    }
  }
}
