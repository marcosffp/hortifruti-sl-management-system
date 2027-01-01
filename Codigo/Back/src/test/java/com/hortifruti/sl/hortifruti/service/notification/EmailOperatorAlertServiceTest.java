package com.hortifruti.sl.hortifruti.service.notification;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.hortifruti.sl.hortifruti.service.notification.email.EmailRecipients;
import com.hortifruti.sl.hortifruti.service.notification.email.EmailService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

class EmailOperatorAlertServiceTest {

  EmailService email = mock(EmailService.class);
  EmailOperatorAlertService alerts = new EmailOperatorAlertService(email);

  @BeforeEach
  void setUp() {
    ReflectionTestUtils.setField(alerts, "managerEmails", "a@x.com, b@y.com");
  }

  @Test
  @DisplayName(
      "NF mantida sem boleto: e-mail aos gestores com ref, agrupamento e a instrução de NÃO reemitir")
  void alertaDeNfSemBoleto() {
    when(email.sendEmail(any(), anyString(), anyString(), any(), any())).thenReturn(true);

    alerts.invoiceKeptWithoutBillet(7L, "ref-1", "timeout");

    ArgumentCaptor<EmailRecipients> to = ArgumentCaptor.forClass(EmailRecipients.class);
    ArgumentCaptor<String> assunto = ArgumentCaptor.forClass(String.class);
    ArgumentCaptor<String> corpo = ArgumentCaptor.forClass(String.class);
    verify(email).sendEmail(to.capture(), assunto.capture(), corpo.capture(), any(), any());
    org.assertj.core.api.Assertions.assertThat(to.getValue().to())
        .containsExactly("a@x.com", "b@y.com");
    org.assertj.core.api.Assertions.assertThat(assunto.getValue())
        .contains("nota fiscal mantida")
        .contains("7");
    org.assertj.core.api.Assertions.assertThat(corpo.getValue())
        .contains("ref-1")
        .contains("NÃO emita outra nota")
        .contains("NF sem Boleto");
  }

  @Test
  @DisplayName("Sem destinatários configurados: só log, nenhum e-mail, nenhuma exceção")
  void semDestinatarios() {
    ReflectionTestUtils.setField(alerts, "managerEmails", " ");

    assertThatCode(() -> alerts.invoiceKeptWithoutBillet(7L, "r", "x")).doesNotThrowAnyException();

    verify(email, never()).sendEmail(any(), anyString(), anyString(), any(), any());
  }

  @Test
  @DisplayName(
      "Falha do provedor de e-mail NUNCA propaga (o fluxo fiscal que alertou não pode quebrar)")
  void falhaDoProvedorNaoPropaga() {
    when(email.sendEmail(any(), anyString(), anyString(), any(), any()))
        .thenThrow(new IllegalStateException("smtp fora"));

    assertThatCode(() -> alerts.invoiceKeptWithoutBillet(7L, "r", "x")).doesNotThrowAnyException();
    assertThatCode(() -> alerts.operationStuck(1L, "NFE_ISSUE", "ref", 10))
        .doesNotThrowAnyException();
  }

  @Test
  @DisplayName("Operação sem desfecho: alerta cita o tipo, a ref e como encerrar manualmente")
  void alertaDeOperacaoPresa() {
    when(email.sendEmail(any(), anyString(), anyString(), any(), any())).thenReturn(true);

    alerts.operationStuck(5L, "BILLET_ISSUE", "SN-1", 10);

    ArgumentCaptor<String> corpo = ArgumentCaptor.forClass(String.class);
    verify(email).sendEmail(any(), anyString(), corpo.capture(), any(), any());
    org.assertj.core.api.Assertions.assertThat(corpo.getValue())
        .contains("BILLET_ISSUE")
        .contains("SN-1")
        .contains("encerre-a manualmente");
  }
}
