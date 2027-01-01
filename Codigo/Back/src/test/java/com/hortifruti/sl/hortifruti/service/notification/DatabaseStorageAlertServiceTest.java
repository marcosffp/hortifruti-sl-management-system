package com.hortifruti.sl.hortifruti.service.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.hortifruti.sl.hortifruti.service.notification.email.EmailTemplateService;
import com.hortifruti.sl.hortifruti.service.scheduler.DatabaseStorageMonitorService;
import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * Alerta de armazenamento (composição e envio do e-mail) — antes da Etapa 2.1-e. Fixa: limite,
 * variáveis do template, destinatários, tolerância a falha de um destinatário, e que HOJE nenhum
 * método é agendado (AUD-044: {@code checkDatabaseStorage} só é chamado manualmente/por teste).
 */
class DatabaseStorageAlertServiceTest {

  DatabaseStorageMonitorService monitor = mock(DatabaseStorageMonitorService.class);
  NotificationCoordinator coordinator = mock(NotificationCoordinator.class);
  EmailTemplateService templates = mock(EmailTemplateService.class);
  DatabaseStorageAlertService service =
      new DatabaseStorageAlertService(monitor, coordinator, templates);

  private void configurar(String emails, String tamanho, String limite) {
    ReflectionTestUtils.setField(service, "overdueNotificationEmails", emails);
    when(monitor.getDatabaseSizeInMB()).thenReturn(new BigDecimal(tamanho));
    when(monitor.getThresholdSizeInMB()).thenReturn(new BigDecimal(limite));
    when(monitor.getMaxStorageInMB()).thenReturn(new BigDecimal("1024"));
    when(templates.processTemplate(eq("database-management"), any())).thenReturn("<corpo>");
  }

  @Test
  void abaixoDoLimiteNaoEnviaNada() {
    configurar("a@x.com", "100", "819.2");

    service.checkDatabaseStorage();

    verify(coordinator, never()).sendEmailOnly(anyString(), anyString(), anyString(), any(), any());
  }

  @Test
  void noLimiteOuAcimaEnviaParaCadaDestinatarioComOAssuntoETemplate() {
    configurar("a@x.com, b@x.com", "819.2", "819.2");

    service.checkDatabaseStorage();

    String assunto = "Alerta: Armazenamento do Banco de Dados Excedido";
    verify(coordinator).sendEmailOnly("a@x.com", assunto, "<corpo>", null, null);
    verify(coordinator).sendEmailOnly("b@x.com", assunto, "<corpo>", null, null);

    @SuppressWarnings("unchecked")
    ArgumentCaptor<Map<String, String>> vars = ArgumentCaptor.forClass(Map.class);
    verify(templates).processTemplate(eq("database-management"), vars.capture());
    assertThat(vars.getValue())
        .containsEntry("STORAGE_PERCENTAGE", "80.0")
        .containsEntry("CURRENT_SIZE", "819.2")
        .containsEntry("MAX_SIZE", "1024");
  }

  @Test
  void falhaEmUmDestinatarioNaoImpedeOsDemais() {
    configurar("a@x.com,b@x.com", "900", "819.2");
    doThrow(new RuntimeException("smtp"))
        .when(coordinator)
        .sendEmailOnly(eq("a@x.com"), anyString(), anyString(), any(), any());

    service.checkDatabaseStorage();

    verify(coordinator).sendEmailOnly(eq("b@x.com"), anyString(), anyString(), any(), any());
  }

  @Test
  void semEmailConfiguradoNaoEnviaENemMontaTemplate() {
    configurar("  ", "900", "819.2");

    service.checkDatabaseStorage();

    verify(coordinator, never()).sendEmailOnly(anyString(), anyString(), anyString(), any(), any());
    verify(templates, never()).processTemplate(anyString(), any());
  }

  @Test
  void envioDeTesteUsaOTamanhoSimuladoEPercentualSobreOMaximo() {
    configurar("a@x.com", "1", "819.2");

    service.sendTestStorageNotification(new BigDecimal("512"));

    @SuppressWarnings("unchecked")
    ArgumentCaptor<Map<String, String>> vars = ArgumentCaptor.forClass(Map.class);
    verify(templates).processTemplate(eq("database-management"), vars.capture());
    assertThat(vars.getValue())
        .containsEntry("STORAGE_PERCENTAGE", "50.0")
        .containsEntry("CURRENT_SIZE", "512");
    verify(coordinator)
        .sendEmailOnly(eq("a@x.com"), anyString(), eq("<corpo>"), eq(null), eq(null));
  }

  @Test
  void hojeNenhumMetodoDoAlertaNemDoMonitorEAgendado() {
    for (Class<?> c :
        new Class<?>[] {DatabaseStorageAlertService.class, DatabaseStorageMonitorService.class}) {
      for (Method m : c.getDeclaredMethods()) {
        assertThat(m.isAnnotationPresent(Scheduled.class)).as(m.toString()).isFalse();
      }
    }
  }
}
