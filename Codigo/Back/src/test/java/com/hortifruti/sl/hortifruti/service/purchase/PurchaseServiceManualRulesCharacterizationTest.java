package com.hortifruti.sl.hortifruti.service.purchase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.hortifruti.sl.hortifruti.dto.purchase.ManualPurchaseItemRequest;
import com.hortifruti.sl.hortifruti.dto.purchase.ManualPurchaseRequest;
import com.hortifruti.sl.hortifruti.exception.purchase.ClientException;
import com.hortifruti.sl.hortifruti.exception.purchase.PurchaseException;
import com.hortifruti.sl.hortifruti.mapper.purchase.InvoiceProductMapper;
import com.hortifruti.sl.hortifruti.mapper.purchase.PurchaseMapper;
import com.hortifruti.sl.hortifruti.model.product.FiscalProduct;
import com.hortifruti.sl.hortifruti.model.purchase.Client;
import com.hortifruti.sl.hortifruti.model.purchase.InvoiceProduct;
import com.hortifruti.sl.hortifruti.model.purchase.Purchase;
import com.hortifruti.sl.hortifruti.repository.product.FiscalProductRepository;
import com.hortifruti.sl.hortifruti.repository.purchase.ClientRepository;
import com.hortifruti.sl.hortifruti.repository.purchase.InvoiceProductRepository;
import com.hortifruti.sl.hortifruti.repository.purchase.PurchaseRepository;
import com.hortifruti.sl.hortifruti.service.purchase.tabelapreco.NotaPrecoOficialChecker;
import com.hortifruti.sl.hortifruti.service.storage.R2StorageService;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

/**
 * Regras de validação e totais da compra manual (criar compra, adicionar item, recalcular total):
 * mensagens, ORDEM das checagens e valores. Escrito ANTES da Etapa 2.2 (extração das regras puras)
 * e mantido sem mudar asserções depois.
 */
class PurchaseServiceManualRulesCharacterizationTest {

  PurchaseRepository purchases = mock(PurchaseRepository.class);
  ClientRepository clients = mock(ClientRepository.class);
  InvoiceProductRepository products = mock(InvoiceProductRepository.class);
  FiscalProductRepository catalog = mock(FiscalProductRepository.class);
  NotaPrecoOficialChecker official = mock(NotaPrecoOficialChecker.class);
  InvoiceProductMapper productMapper = mock(InvoiceProductMapper.class);

  PurchaseService service =
      new PurchaseService(
          mock(PurchaseProcessingService.class),
          purchases,
          clients,
          productMapper,
          mock(PurchaseMapper.class),
          products,
          catalog,
          mock(R2StorageService.class),
          official);

  Client client = Client.builder().id(10L).build();
  static final LocalDate DATA = LocalDate.of(2026, 3, 2);

  @BeforeEach
  void setUp() {
    when(official.precoOficial(any(), any(), any())).thenReturn(Optional.empty());
    when(purchases.save(any(Purchase.class)))
        .thenAnswer(
            i -> {
              Purchase p = i.getArgument(0);
              if (p.getId() == null) p.setId(1L);
              if (p.getCreatedAt() == null)
                p.setCreatedAt(java.time.LocalDateTime.of(2026, 3, 2, 10, 0));
              return p;
            });
    when(products.save(any(InvoiceProduct.class))).thenAnswer(i -> i.getArgument(0));
  }

  private FiscalProduct produto(String code) {
    FiscalProduct fp = mock(FiscalProduct.class);
    when(fp.getCode()).thenReturn(code);
    when(fp.getDescription()).thenReturn("Produto " + code);
    when(fp.getUnidadeComercial()).thenReturn("KG");
    when(fp.getId()).thenReturn(Long.valueOf(code.hashCode()));
    return fp;
  }

  private void catalogo(String code) {
    FiscalProduct fp = produto(code);
    when(catalog.findByCode(code)).thenReturn(Optional.of(fp));
  }

  private ManualPurchaseItemRequest item(String code, String qtd, String preco) {
    return new ManualPurchaseItemRequest(
        code,
        qtd == null ? null : new BigDecimal(qtd),
        preco == null ? null : new BigDecimal(preco));
  }

  private ManualPurchaseRequest req(ManualPurchaseItemRequest... itens) {
    return new ManualPurchaseRequest(10L, DATA, List.of(itens));
  }

  // --------------------------------------------------------------------------------------------
  // createManualPurchase
  // --------------------------------------------------------------------------------------------

  @Test
  void semItensRecusaAntesDeConsultarOCliente() {
    assertThatThrownBy(
            () -> service.createManualPurchase(new ManualPurchaseRequest(10L, DATA, null)))
        .isInstanceOf(PurchaseException.class)
        .hasMessage("A compra precisa ter ao menos um item.");
    assertThatThrownBy(
            () -> service.createManualPurchase(new ManualPurchaseRequest(10L, DATA, List.of())))
        .hasMessage("A compra precisa ter ao menos um item.");
    verifyNoInteractions(clients);
  }

  @Test
  void clienteInexistenteEhRecusado() {
    when(clients.findById(10L)).thenReturn(Optional.empty());
    assertThatThrownBy(() -> service.createManualPurchase(req(item("1", "1", "1"))))
        .isInstanceOf(ClientException.class)
        .hasMessage("Cliente não encontrado com o ID: 10");
  }

  @Test
  void quantidadeNulaOuZeroEPrecoNuloOuNegativoSaoRecusadosComSuasMensagens() {
    when(clients.findById(10L)).thenReturn(Optional.of(client));
    for (String q : new String[] {null, "0", "-1"}) {
      assertThatThrownBy(() -> service.createManualPurchase(req(item("1", q, "5"))))
          .hasMessage("A quantidade do item deve ser maior que zero.");
    }
    for (String p : new String[] {null, "-0.01"}) {
      assertThatThrownBy(() -> service.createManualPurchase(req(item("1", "1", p))))
          .hasMessage("O preço do item não pode ser negativo.");
    }
  }

  @Test
  void validacaoDoItemOcorreAntesDaBuscaNoCatalogo_eQuantidadeAntesDoPreco() {
    when(clients.findById(10L)).thenReturn(Optional.of(client));

    // quantidade inválida E código inexistente: vale a mensagem de quantidade
    assertThatThrownBy(() -> service.createManualPurchase(req(item("X", "0", "5"))))
        .hasMessage("A quantidade do item deve ser maior que zero.");
    // quantidade E preço inválidos: vale a quantidade
    assertThatThrownBy(() -> service.createManualPurchase(req(item("X", "0", "-5"))))
        .hasMessage("A quantidade do item deve ser maior que zero.");
    verify(catalog, never()).findByCode(any());
  }

  @Test
  void produtoForaDoCatalogoEhRecusado() {
    when(clients.findById(10L)).thenReturn(Optional.of(client));
    when(catalog.findByCode("X")).thenReturn(Optional.empty());

    assertThatThrownBy(() -> service.createManualPurchase(req(item("X", "1", "5"))))
        .isInstanceOf(PurchaseException.class)
        .hasMessage("Produto não encontrado no catálogo para o código: X");
  }

  @Test
  void itemInvalidoNoMeioInterrompeSemSalvarNada() {
    when(clients.findById(10L)).thenReturn(Optional.of(client));
    catalogo("A");

    assertThatThrownBy(
            () -> service.createManualPurchase(req(item("A", "1", "5"), item("A", "0", "5"))))
        .hasMessage("A quantidade do item deve ser maior que zero.");
    verify(purchases, never()).save(any());
  }

  @Test
  void totalZeroEhRecusado_comPrecoZeroPermitidoNoItem() {
    when(clients.findById(10L)).thenReturn(Optional.of(client));
    catalogo("A");

    assertThatThrownBy(() -> service.createManualPurchase(req(item("A", "2", "0"))))
        .isInstanceOf(PurchaseException.class)
        .hasMessage("O total da compra não pode ser zero ou negativo.");
    verify(purchases, never()).save(any());
  }

  @Test
  void totalEhASomaDePrecoVezesQuantidade() {
    when(clients.findById(10L)).thenReturn(Optional.of(client));
    catalogo("A");
    catalogo("B");

    Purchase p = service.createManualPurchase(req(item("A", "2", "3.50"), item("B", "1.5", "10")));

    assertThat(p.getTotal()).isEqualByComparingTo("22.00");
    assertThat(p.getInvoiceProducts()).hasSize(2);
  }

  // --------------------------------------------------------------------------------------------
  // addInvoiceProduct
  // --------------------------------------------------------------------------------------------

  @Test
  void adicionarItemEmCompraInexistenteEhRecusado() {
    when(purchases.findById(9L)).thenReturn(Optional.empty());
    assertThatThrownBy(() -> service.addInvoiceProduct(9L, item("A", "1", "1")))
        .isInstanceOf(PurchaseException.class)
        .hasMessage("Compra não encontrada com o ID: 9");
  }

  @Test
  void adicionarItemAplicaAsMesmasValidacoesNaMesmaOrdem() {
    Purchase compra = Purchase.builder().id(9L).client(client).total(BigDecimal.ZERO).build();
    when(purchases.findById(9L)).thenReturn(Optional.of(compra));

    assertThatThrownBy(() -> service.addInvoiceProduct(9L, item("X", "0", "-1")))
        .hasMessage("A quantidade do item deve ser maior que zero.");
    assertThatThrownBy(() -> service.addInvoiceProduct(9L, item("X", "1", null)))
        .hasMessage("O preço do item não pode ser negativo.");
    verify(catalog, never()).findByCode(any());

    when(catalog.findByCode("X")).thenReturn(Optional.empty());
    assertThatThrownBy(() -> service.addInvoiceProduct(9L, item("X", "1", "1")))
        .hasMessage("Produto não encontrado no catálogo para o código: X");
  }

  @Test
  void adicionarItemSalvaComOPrecoInformadoERecalculaOTotalDaCompra() {
    Purchase compra = Purchase.builder().id(9L).client(client).total(BigDecimal.ZERO).build();
    InvoiceProduct existente =
        InvoiceProduct.builder()
            .code("Z")
            .name("Z")
            .price(new BigDecimal("4"))
            .quantity(new BigDecimal("2"))
            .build();
    compra.setInvoiceProducts(new ArrayList<>(List.of(existente)));
    when(purchases.findById(9L)).thenReturn(Optional.of(compra));
    catalogo("A");

    service.addInvoiceProduct(9L, item("A", "3", "5"));

    ArgumentCaptor<InvoiceProduct> c = ArgumentCaptor.forClass(InvoiceProduct.class);
    verify(products).save(c.capture());
    assertThat(c.getValue().getPrice()).isEqualByComparingTo("5");
    assertThat(c.getValue().getQuantity()).isEqualByComparingTo("3");
    assertThat(c.getValue().getPurchase()).isSameAs(compra);
    // recalculateTotal relê a compra: 4*2 (existente na lista) = 8 (o item novo não está na lista)
    assertThat(compra.getTotal()).isEqualByComparingTo("8");
    verify(purchases).save(compra);
  }

  // --------------------------------------------------------------------------------------------
  // recalculateTotal
  // --------------------------------------------------------------------------------------------

  @Test
  void recalcularSomaPrecoVezesQuantidadeESalva() {
    Purchase compra = Purchase.builder().id(9L).client(client).total(BigDecimal.ONE).build();
    compra.setInvoiceProducts(
        List.of(
            InvoiceProduct.builder()
                .price(new BigDecimal("2.50"))
                .quantity(new BigDecimal("4"))
                .build(),
            InvoiceProduct.builder()
                .price(new BigDecimal("1"))
                .quantity(new BigDecimal("0.5"))
                .build()));
    when(purchases.findById(9L)).thenReturn(Optional.of(compra));

    service.recalculateTotal(9L);

    assertThat(compra.getTotal()).isEqualByComparingTo("10.50");
    verify(purchases).save(compra);
  }

  @Test
  void recalcularCompraSemItensZeraOTotal_eCompraInexistenteEhRecusada() {
    Purchase vazia = Purchase.builder().id(9L).client(client).total(BigDecimal.TEN).build();
    vazia.setInvoiceProducts(List.of());
    when(purchases.findById(9L)).thenReturn(Optional.of(vazia));
    service.recalculateTotal(9L);
    assertThat(vazia.getTotal()).isEqualByComparingTo("0");

    when(purchases.findById(8L)).thenReturn(Optional.empty());
    assertThatThrownBy(() -> service.recalculateTotal(8L))
        .hasMessage("Compra não encontrada com o ID: 8");
  }
}
