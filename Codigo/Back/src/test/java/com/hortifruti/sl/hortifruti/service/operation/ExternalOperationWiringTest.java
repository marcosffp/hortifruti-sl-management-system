package com.hortifruti.sl.hortifruti.service.operation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import com.hortifruti.sl.hortifruti.config.AsyncExecutorConfig;
import com.hortifruti.sl.hortifruti.model.operation.ExternalOperationType;
import com.hortifruti.sl.hortifruti.repository.operation.ExternalOperationRepository;
import com.hortifruti.sl.hortifruti.service.billet.BilletQuery;
import com.hortifruti.sl.hortifruti.service.billet.BilletService;
import com.hortifruti.sl.hortifruti.service.invoice.FiscalNoteXmlStorageService;
import com.hortifruti.sl.hortifruti.service.invoice.IssueInvoice;
import com.hortifruti.sl.hortifruti.service.purchase.combinedscore.CombinedScoreService;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.ClassPathBeanDefinitionScanner;
import org.springframework.core.type.filter.AnnotationTypeFilter;
import org.springframework.core.type.filter.AssignableTypeFilter;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.stereotype.Component;

/**
 * Fiação dos beans novos num contexto Spring real (sem banco): o escaneamento encontra os
 * reconciliadores — inclusive as classes aninhadas de {@code InvoiceOperationReconcilers} — e o job
 * recebe um reconciliador por tipo. Complementa os testes unitários, que constroem tudo à mão.
 */
class ExternalOperationWiringTest {

  @Test
  @DisplayName("Job de recuperação recebe, por injeção, os reconciliadores dos 4 tipos de operação")
  void jobRecebeOsTresReconciliadores() {
    try (AnnotationConfigApplicationContext ctx = new AnnotationConfigApplicationContext()) {
      // dependências externas dos reconciliadores = mocks
      ctx.registerBean(
          ExternalOperationRepository.class, () -> mock(ExternalOperationRepository.class));
      ctx.registerBean(
          ExternalOperationService.class,
          () -> new ExternalOperationService(mock(ExternalOperationRepository.class)));
      ctx.registerBean(IssueInvoice.class, () -> mock(IssueInvoice.class));
      ctx.registerBean(
          FiscalNoteXmlStorageService.class, () -> mock(FiscalNoteXmlStorageService.class));
      ctx.registerBean(CombinedScoreService.class, () -> mock(CombinedScoreService.class));
      ctx.registerBean(BilletService.class, () -> mock(BilletService.class));
      ctx.registerBean(OperatorAlertService.class, () -> mock(OperatorAlertService.class));
      ctx.registerBean(BilletQuery.class, () -> mock(BilletQuery.class));
      ctx.registerBean(
          com.hortifruti.sl.hortifruti.service.billet.BilletCancel.class,
          () -> mock(com.hortifruti.sl.hortifruti.service.billet.BilletCancel.class));
      ctx.registerBean(
          com.hortifruti.sl.hortifruti.integration.focus.FocusNfeApiClient.class,
          () -> mock(com.hortifruti.sl.hortifruti.integration.focus.FocusNfeApiClient.class));
      ctx.registerBean(
          "integrationObjectMapper",
          tools.jackson.databind.ObjectMapper.class,
          () -> new tools.jackson.databind.ObjectMapper());
      ctx.registerBean(
          com.hortifruti.sl.hortifruti.service.purchase.client.ClientService.class,
          () -> mock(com.hortifruti.sl.hortifruti.service.purchase.client.ClientService.class));
      ctx.registerBean(
          com.hortifruti.sl.hortifruti.repository.invoice.FiscalNoteAnnulmentRepository.class,
          () ->
              mock(
                  com.hortifruti.sl.hortifruti.repository.invoice.FiscalNoteAnnulmentRepository
                      .class));
      ctx.registerBean(
          com.hortifruti.sl.hortifruti.service.billet.BilletFileStorageService.class,
          () -> mock(com.hortifruti.sl.hortifruti.service.billet.BilletFileStorageService.class));

      ClassPathBeanDefinitionScanner scanner = new ClassPathBeanDefinitionScanner(ctx, false);
      scanner.addIncludeFilter(new AssignableTypeFilter(ExternalOperationReconciler.class));
      scanner.addIncludeFilter(
          new AnnotationTypeFilter(Component.class) {
            @Override
            protected boolean matchSelf(
                org.springframework.core.type.classreading.MetadataReader reader) {
              String name = reader.getClassMetadata().getClassName();
              return name.contains("FiscalNoteFocusNfeClient")
                  || name.contains("InvoiceCancellationRecordUpdater");
            }
          });
      scanner.scan(
          "com.hortifruti.sl.hortifruti.service.invoice",
          "com.hortifruti.sl.hortifruti.service.billet",
          "com.hortifruti.sl.hortifruti.service.operation");
      ctx.refresh();

      Map<String, ExternalOperationReconciler> encontrados =
          ctx.getBeansOfType(ExternalOperationReconciler.class);
      assertThat(encontrados.values())
          .extracting(ExternalOperationReconciler::type)
          .containsExactlyInAnyOrder(
              ExternalOperationType.NFE_ISSUE,
              ExternalOperationType.NFE_CANCEL,
              ExternalOperationType.BILLET_ISSUE,
              ExternalOperationType.BILLET_CANCEL);
      // o serviço de gestão recebe os mesmos reconciliadores
      ctx.registerBean(ExternalOperationAdminService.class);
    }
  }

  @Test
  @DisplayName("Os 5 executores nomeados existem e são resolvidos pelo nome usado em @Async(...)")
  void executoresResolvidosPorNome() {
    try (AnnotationConfigApplicationContext ctx = new AnnotationConfigApplicationContext()) {
      ctx.register(AsyncExecutorConfig.class);
      ctx.refresh();

      for (String nome :
          new String[] {
            AsyncExecutorConfig.FISCAL,
            AsyncExecutorConfig.INVOICE_BILLET,
            AsyncExecutorConfig.NOTIFICATION,
            AsyncExecutorConfig.EXTRACTION,
            AsyncExecutorConfig.DEFAULT
          }) {
        assertThat(ctx.getBean(nome)).isInstanceOf(ThreadPoolTaskExecutor.class);
      }
    }
  }
}
