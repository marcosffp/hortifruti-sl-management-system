package com.hortifruti.sl.hortifruti.service.purchase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.hortifruti.sl.hortifruti.exception.purchase.PurchaseException;
import com.hortifruti.sl.hortifruti.mapper.purchase.InvoiceProductMapper;
import com.hortifruti.sl.hortifruti.mapper.purchase.PurchaseMapper;
import com.hortifruti.sl.hortifruti.model.purchase.Purchase;
import com.hortifruti.sl.hortifruti.repository.product.FiscalProductRepository;
import com.hortifruti.sl.hortifruti.repository.purchase.ClientRepository;
import com.hortifruti.sl.hortifruti.repository.purchase.InvoiceProductRepository;
import com.hortifruti.sl.hortifruti.repository.purchase.PurchaseRepository;
import com.hortifruti.sl.hortifruti.service.purchase.tabelapreco.NotaPrecoOficialChecker;
import com.hortifruti.sl.hortifruti.service.storage.R2StorageService;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;
import org.springframework.transaction.support.DefaultTransactionStatus;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Prova que o download do comprovante no R2 NÃO acontece dentro de uma transação (Etapa 2.4). Usa o
 * proxy transacional REAL do Spring com um gerenciador de transação de teste; o R2 é simulado e
 * registra se havia transação ativa no instante da chamada. Nenhum acesso ao R2 real.
 */
class PurchaseServiceImageTransactionTest {

  static final AtomicBoolean TX_ATIVA_NO_DOWNLOAD = new AtomicBoolean();
  static final PurchaseRepository PURCHASES = mock(PurchaseRepository.class);
  static final R2StorageService R2 = mock(R2StorageService.class);

  /** Transação "falsa": só ativa os mecanismos do Spring (flag de transação ativa). */
  static class FakeTx extends AbstractPlatformTransactionManager {
    @Override
    protected Object doGetTransaction() {
      return new Object();
    }

    @Override
    protected void doBegin(Object tx, TransactionDefinition def) {}

    @Override
    protected void doCommit(DefaultTransactionStatus status) {}

    @Override
    protected void doRollback(DefaultTransactionStatus status) {}
  }

  @Configuration
  @EnableTransactionManagement
  static class Config {
    @Bean
    PlatformTransactionManager transactionManager() {
      return new FakeTx();
    }

    @Bean
    PurchaseService purchaseService() {
      return new PurchaseService(
          mock(PurchaseProcessingService.class),
          PURCHASES,
          mock(ClientRepository.class),
          mock(InvoiceProductMapper.class),
          mock(PurchaseMapper.class),
          mock(InvoiceProductRepository.class),
          mock(FiscalProductRepository.class),
          R2,
          mock(NotaPrecoOficialChecker.class));
    }
  }

  AnnotationConfigApplicationContext ctx;
  PurchaseService service;

  @BeforeEach
  void setUp() {
    org.mockito.Mockito.reset(PURCHASES, R2);
    TX_ATIVA_NO_DOWNLOAD.set(false);
    ctx = new AnnotationConfigApplicationContext(Config.class);
    service = ctx.getBean(PurchaseService.class);
  }

  @AfterEach
  void tearDown() {
    ctx.close();
  }

  @Test
  @DisplayName("buscarImagem baixa do R2 FORA de qualquer transação e devolve bytes + content-type")
  void downloadForaDaTransacao() {
    Purchase p = new Purchase();
    p.setImagemR2Key("comprovantes/x.png");
    when(PURCHASES.findById(5L)).thenReturn(Optional.of(p));
    when(R2.download(anyString()))
        .thenAnswer(
            i -> {
              TX_ATIVA_NO_DOWNLOAD.set(
                  TransactionSynchronizationManager.isActualTransactionActive());
              return new byte[] {1, 2};
            });

    PurchaseService.ImagemCompra imagem = service.buscarImagem(5L);

    assertThat(TX_ATIVA_NO_DOWNLOAD).as("transação ativa durante o download do R2").isFalse();
    assertThat(imagem.bytes()).containsExactly(1, 2);
    assertThat(imagem.contentType()).isEqualTo("image/png");
  }

  @Test
  @DisplayName("jpeg por padrão; compra inexistente e sem foto mantêm as mensagens")
  void contentTypeEErros() {
    Purchase p = new Purchase();
    p.setImagemR2Key("comprovantes/x.jpg");
    when(PURCHASES.findById(5L)).thenReturn(Optional.of(p));
    when(R2.download("comprovantes/x.jpg")).thenReturn(new byte[] {9});
    assertThat(service.buscarImagem(5L).contentType()).isEqualTo("image/jpeg");

    when(PURCHASES.findById(6L)).thenReturn(Optional.empty());
    assertThatThrownBy(() -> service.buscarImagem(6L))
        .isInstanceOf(PurchaseException.class)
        .hasMessage("Compra não encontrada com o ID: 6");

    when(PURCHASES.findById(7L)).thenReturn(Optional.of(new Purchase()));
    assertThatThrownBy(() -> service.buscarImagem(7L))
        .isInstanceOf(PurchaseException.class)
        .hasMessage("Esta compra não tem foto de comprovante anexada.");
  }
}
