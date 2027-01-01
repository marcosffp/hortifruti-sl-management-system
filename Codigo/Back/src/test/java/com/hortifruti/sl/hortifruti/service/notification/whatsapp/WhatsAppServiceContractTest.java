package com.hortifruti.sl.hortifruti.service.notification.whatsapp;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.hortifruti.sl.hortifruti.exception.notification.NotificationException;
import com.hortifruti.sl.hortifruti.exception.notification.NotificationOutcomeUnknownException;
import java.io.IOException;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

/**
 * Contrato do envio por WhatsApp (UltraMsg) contra servidor simulado — nenhuma mensagem real.
 * Escrito antes da extração do cliente HTTP para {@code integration.whatsapp}; as asserções não
 * mudaram depois dela.
 */
class WhatsAppServiceContractTest {

  private static final String TEXT_URL = "https://ultra.test/inst1/messages/chat?token=tok";
  private static final String DOC_URL = "https://ultra.test/inst1/messages/document?token=tok";

  MockRestServiceServer server;
  WhatsAppService service;

  @BeforeEach
  void setUp() {
    RestClient.Builder builder = RestClient.builder();
    server = MockRestServiceServer.bindTo(builder).build();
    service =
        WhatsAppTestSupport.newService(builder.build(), "tok", "inst1", "https://ultra.test/");
  }

  @Test
  @DisplayName("texto: POST form-urlencoded com to (E.164) e body; 2xx sem erro => true")
  void textoComSucesso() {
    server
        .expect(requestTo(TEXT_URL))
        .andExpect(method(HttpMethod.POST))
        .andExpect(header("Content-Type", "application/x-www-form-urlencoded"))
        .andExpect(content().formData(form("to", "+5531988887777", "body", "olá mundo")))
        .andRespond(withSuccess("{\"sent\":\"true\"}", MediaType.APPLICATION_JSON));

    assertThat(service.sendTextMessage("(31) 98888-7777", "olá mundo")).isTrue();
    server.verify();
  }

  @Test
  @DisplayName("texto: corpo com \"error\" => false (sem exceção)")
  void textoComErroNoCorpo() {
    server
        .expect(requestTo(TEXT_URL))
        .andRespond(withSuccess("{\"error\":\"instancia offline\"}", MediaType.APPLICATION_JSON));

    assertThat(service.sendTextMessage("31988887777", "x")).isFalse();
  }

  @Test
  @DisplayName(
      "texto: erro HTTP e timeout (a chamada saiu) viram resultado DESCONHECIDO, com a mensagem"
          + " original")
  void textoComFalhaDeTransporte() {
    server.expect(requestTo(TEXT_URL)).andRespond(withStatus(HttpStatus.INTERNAL_SERVER_ERROR));
    assertThatThrownBy(() -> service.sendTextMessage("31988887777", "x"))
        .isInstanceOf(NotificationOutcomeUnknownException.class)
        .hasMessageStartingWith(
            "Erro ao enviar mensagem WhatsApp para 31988887777 (o envio pode ter ocorrido): ");

    server.reset();
    server.expect(requestTo(TEXT_URL)).andRespond(withException(new IOException("timeout")));
    assertThatThrownBy(() -> service.sendTextMessage("31988887777", "x"))
        .isInstanceOf(NotificationOutcomeUnknownException.class)
        .hasMessageContaining("timeout");
  }

  @Test
  @DisplayName("telefone: formatos aceitos e rejeitados")
  void formatosDeTelefone() {
    String[][] casos = {
      {"5531988887777", "+5531988887777"},
      {"31988887777", "+5531988887777"},
      {"3188887777", "+5531988887777"},
      {"988887777", "+5531988887777"},
      {"88887777", "+5531988887777"},
    };
    for (String[] caso : casos) {
      server.reset();
      server
          .expect(requestTo(TEXT_URL))
          .andExpect(content().formData(form("to", caso[1], "body", "m")))
          .andRespond(withSuccess("{}", MediaType.APPLICATION_JSON));
      assertThat(service.sendTextMessage(caso[0], "m")).isTrue();
    }
    assertThatThrownBy(() -> service.sendTextMessage("123", "m"))
        .isInstanceOf(NotificationException.class)
        .hasMessageContaining("Formato de número de telefone não reconhecido: 123");
    assertThatThrownBy(() -> service.sendTextMessage(" ", "m"))
        .isInstanceOf(NotificationException.class)
        .hasMessageContaining("Número de telefone não pode ser vazio");
  }

  @Test
  @DisplayName("documento: filename, document em base64 e caption quando há mensagem")
  void documentoComLegenda() {
    server
        .expect(requestTo(DOC_URL))
        .andExpect(method(HttpMethod.POST))
        .andExpect(header("Content-Type", "application/x-www-form-urlencoded"))
        .andExpect(
            content()
                .formData(
                    form(
                        "to", "+5531988887777",
                        "filename", "boleto.pdf",
                        "document", "AQID",
                        "caption", "segue")))
        .andRespond(withSuccess("{\"sent\":\"true\"}", MediaType.APPLICATION_JSON));

    assertThat(service.sendDocument("31988887777", "segue", new byte[] {1, 2, 3}, "boleto.pdf"))
        .isTrue();
    server.verify();
  }

  @Test
  @DisplayName("documento: sem mensagem não envia caption")
  void documentoSemLegenda() {
    server
        .expect(requestTo(DOC_URL))
        .andExpect(
            content()
                .formData(form("to", "+5531988887777", "filename", "a.xml", "document", "AQID")))
        .andRespond(withSuccess("{}", MediaType.APPLICATION_JSON));

    assertThat(service.sendDocument("31988887777", "", new byte[] {1, 2, 3}, "a.xml")).isTrue();
  }

  @Test
  @DisplayName(
      "documento: corpo com \"error\" é recusa CONFIRMADA do provedor (NotificationException, não"
          + " desconhecido)")
  void documentoComErroNoCorpo() {
    server
        .expect(requestTo(DOC_URL))
        .andRespond(withSuccess("{\"error\":\"x\"}", MediaType.APPLICATION_JSON));

    assertThatThrownBy(() -> service.sendDocument("31988887777", null, new byte[] {1}, "a.pdf"))
        .isInstanceOf(NotificationException.class)
        .isNotInstanceOf(NotificationOutcomeUnknownException.class)
        .hasMessage("Erro ao enviar documento WhatsApp para 31988887777: {\"error\":\"x\"}");
  }

  @Test
  @DisplayName("documento: erro HTTP (502) vira resultado DESCONHECIDO: o envio pode ter ocorrido")
  void documentoComErroHttp() {
    server.expect(requestTo(DOC_URL)).andRespond(withStatus(HttpStatus.BAD_GATEWAY));
    assertThatThrownBy(() -> service.sendDocument("31988887777", null, new byte[] {1}, "a.pdf"))
        .isInstanceOf(NotificationOutcomeUnknownException.class)
        .hasMessageStartingWith(
            "Erro ao enviar documento WhatsApp para 31988887777 (o envio pode ter ocorrido): ");
  }

  @Test
  @DisplayName("múltiplos documentos: validações e sequência texto + documento")
  void multiplosDocumentos() {
    assertThatThrownBy(() -> service.sendMultipleDocuments("31988887777", "m", null, List.of()))
        .hasMessage("Listas de documentos ou nomes são nulas!");
    assertThatThrownBy(
            () -> service.sendMultipleDocuments("31988887777", "m", List.of(), List.of()))
        .hasMessage("Lista de documentos está vazia!");
    assertThatThrownBy(
            () ->
                service.sendMultipleDocuments(
                    "31988887777", "m", List.of(new byte[] {1}), List.of("a", "b")))
        .hasMessage("Listas de documentos e nomes têm tamanhos diferentes!");

    server.expect(requestTo(TEXT_URL)).andRespond(withSuccess("{}", MediaType.APPLICATION_JSON));
    server
        .expect(requestTo(DOC_URL))
        .andExpect(
            content()
                .formData(
                    form(
                        "to", "+5531988887777",
                        "filename", "a.pdf",
                        "document", "AQ==",
                        "caption", "Documento: a.pdf")))
        .andRespond(withSuccess("{}", MediaType.APPLICATION_JSON));

    assertThat(
            service.sendMultipleDocuments(
                "31988887777", "msg", List.of(new byte[] {1}), List.of("a.pdf")))
        .isTrue();
    server.verify();
  }

  private static org.springframework.util.MultiValueMap<String, String> form(String... kv) {
    var map = new org.springframework.util.LinkedMultiValueMap<String, String>();
    for (int i = 0; i < kv.length; i += 2) {
      map.add(kv[i], kv[i + 1]);
    }
    return map;
  }
}
