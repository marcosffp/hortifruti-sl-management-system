package com.hortifruti.sl.hortifruti.service.notification.email;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.hortifruti.sl.hortifruti.exception.notification.NotificationException;
import com.sendgrid.helpers.mail.Mail;
import com.sendgrid.helpers.mail.objects.Attachments;
import com.sendgrid.helpers.mail.objects.Content;
import com.sendgrid.helpers.mail.objects.Email;
import com.sendgrid.helpers.mail.objects.Personalization;
import java.io.IOException;
import org.junit.jupiter.api.Test;

/**
 * Garante que o SDK do SendGrid funciona SEM o BouncyCastle no classpath de runtime (o {@code
 * bcprov-jdk15on} foi removido da árvore ao subir o SDK para 4.10.3) e que o JSON enviado à API v3
 * mantém o formato usado por {@link SendGridEmailSender}.
 */
class SendGridSdkRuntimeTest {

  @Test
  void bouncyCastleDescontinuadoNaoEstaNoClasspath() {
    assertThat(
            getClass()
                .getClassLoader()
                .getResource("org/bouncycastle/jce/provider/BouncyCastleProvider.class"))
        .as("a linha jdk15on não pode voltar (ver regra do Enforcer no pom.xml)")
        .satisfiesAnyOf(
            url -> assertThat(url).isNull(),
            url -> assertThat(url.toString()).doesNotContain("jdk15on"));
  }

  @Test
  void montaCorpoDaApiV3ComDestinatariosEAnexo() throws IOException {
    Mail mail = new Mail();
    mail.setFrom(new Email("de@exemplo.invalid"));
    mail.setSubject("Assunto");
    mail.addContent(new Content("text/html", "<p>oi</p>"));
    Personalization p = new Personalization();
    p.addTo(new Email("para@exemplo.invalid"));
    p.addCc(new Email("cc@exemplo.invalid"));
    p.addBcc(new Email("cco@exemplo.invalid"));
    mail.addPersonalization(p);
    Attachments a = new Attachments();
    a.setContent("YWJj");
    a.setFilename("a.pdf");
    a.setDisposition("attachment");
    mail.addAttachments(a);

    String json = mail.build();

    assertThat(json)
        .contains("\"subject\":\"Assunto\"")
        .contains("para@exemplo.invalid")
        .contains("cc@exemplo.invalid")
        .contains("cco@exemplo.invalid")
        .contains("\"filename\":\"a.pdf\"")
        .contains("\"disposition\":\"attachment\"");
  }

  @Test
  void semChaveConfiguradaFalhaAntesDeChamarARede() {
    SendGridEmailSender sender = new SendGridEmailSender();
    assertThatThrownBy(() -> sender.sendSimpleEmail("a@exemplo.invalid", "x", "y"))
        .isInstanceOf(NotificationException.class)
        .hasMessageContaining("API key");
  }
}
