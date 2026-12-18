package com.hortifruti.sl.hortifruti.integration.focus;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.hortifruti.sl.hortifruti.exception.invoice.InvoiceException;
import java.util.Base64;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.client.ExpectedCount;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestTemplate;

/**
 * Complemento do contrato HTTP da Focus NFe (servidor simulado, nenhuma chamada real): 201/202,
 * parâmetros da consulta, 404/422, corpo inválido, justificativa e download de arquivo.
 */
class FocusNfeApiClientContractTest {

  private static final String BASE = "https://focus.test";
  private static final String BASIC =
      "Basic " + Base64.getEncoder().encodeToString("tok:".getBytes());

  MockRestServiceServer server;
  FocusNfeApiClient client;

  @BeforeEach
  void setUp() {
    RestTemplate restTemplate = new RestTemplate();
    server = MockRestServiceServer.bindTo(restTemplate).build();
    client = new FocusNfeApiClient(restTemplate);
    ReflectionTestUtils.setField(client, "focusNfeToken", " tok ");
    ReflectionTestUtils.setField(client, "focusNfeApiUrl", BASE);
  }

  @Test
  @DisplayName("emissão: 201 (autorizada) e 202 (processando) são sucesso e devolvem o corpo bruto")
  void emissao201e202() {
    server
        .expect(requestTo(BASE + "/v2/nfe?ref=r1"))
        .andExpect(method(HttpMethod.POST))
        .andExpect(header("Authorization", BASIC))
        .andExpect(header("Content-Type", "application/json"))
        .andRespond(
            withStatus(HttpStatus.CREATED)
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"status\":\"autorizado\"}"));
    server
        .expect(requestTo(BASE + "/v2/nfe?ref=r2"))
        .andRespond(
            withStatus(HttpStatus.ACCEPTED)
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"status\":\"processando_autorizacao\"}"));

    assertThat(client.sendRequest("r1", "{}")).contains("autorizado");
    assertThat(client.sendRequest("r2", "{}")).contains("processando_autorizacao");
    server.verify();
  }

  @Test
  @DisplayName(
      "consulta: GET /v2/nfe/{ref}?completa=1 com Basic; corpo inválido é devolvido bruto (parse é do chamador)")
  void consultaEParametros() {
    server
        .expect(requestTo(BASE + "/v2/nfe/r1?completa=1"))
        .andExpect(method(HttpMethod.GET))
        .andExpect(header("Authorization", BASIC))
        .andRespond(withSuccess("resposta invalida", MediaType.APPLICATION_JSON));

    assertThat(client.sendGetRequest("r1", 1)).isEqualTo("resposta invalida");
    server.verify();
  }

  @Test
  @DisplayName("consulta com 422: InvoiceException com causa HttpClientErrorException, sem reenvio")
  void consulta422() {
    server
        .expect(ExpectedCount.once(), requestTo(BASE + "/v2/nfe/r1?completa=1"))
        .andRespond(
            withStatus(HttpStatus.UNPROCESSABLE_ENTITY)
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"codigo\":\"x\"}"));

    assertThatThrownBy(() -> client.sendGetRequest("r1", 1))
        .isInstanceOf(InvoiceException.class)
        .hasMessage("Erro ao consultar a NFe com referência: r1")
        .hasCauseInstanceOf(HttpClientErrorException.UnprocessableEntity.class);
    server.verify();
  }

  @Test
  @DisplayName(
      "cancelamento 422 com corpo não-JSON: mensagem usa o corpo; causa preservada; sem reenvio")
  void cancelamento422CorpoInvalido() {
    server
        .expect(ExpectedCount.once(), requestTo(BASE + "/v2/nfe/r1"))
        .andExpect(method(HttpMethod.DELETE))
        .andRespond(withStatus(HttpStatus.UNPROCESSABLE_ENTITY).body("falha sem json"));

    assertThatThrownBy(() -> client.cancelInvoice("r1", "Justificativa com tamanho valido"))
        .isInstanceOf(InvoiceException.class)
        .hasMessage("Erro ao cancelar a NF-e com referência r1: falha sem json")
        .hasCauseInstanceOf(HttpClientErrorException.class);
    server.verify();
  }

  @Test
  @DisplayName("cancelamento 422 erro_cancelamento é falha (nunca cancelada só por receber 422)")
  void cancelamentoErroCancelamento() {
    server
        .expect(requestTo(BASE + "/v2/nfe/r1"))
        .andRespond(
            withStatus(HttpStatus.UNPROCESSABLE_ENTITY)
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"codigo\":\"erro_cancelamento\",\"mensagem\":\"prazo expirado\"}"));

    assertThatThrownBy(() -> client.cancelInvoice("r1", "Justificativa com tamanho valido"))
        .isInstanceOf(InvoiceException.class)
        .isNotInstanceOf(
            com.hortifruti.sl.hortifruti.exception.invoice.InvoiceAlreadyCancelledException.class)
        .hasMessage("Erro ao cancelar a NF-e com referência r1: prazo expirado");
  }

  @Test
  @DisplayName("justificativa: 14 e 256 caracteres rejeitadas sem HTTP; 15 e 255 aceitas")
  void justificativa() {
    assertThatThrownBy(() -> client.cancelInvoice("r1", "x".repeat(14)))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessage("A justificativa deve conter entre 15 e 255 caracteres.");
    assertThatThrownBy(() -> client.cancelInvoice("r1", "x".repeat(256)))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> client.cancelInvoice("r1", null))
        .isInstanceOf(IllegalArgumentException.class);

    server
        .expect(ExpectedCount.times(2), requestTo(BASE + "/v2/nfe/r1"))
        .andExpect(content().json("{\"justificativa\":\"" + "x".repeat(15) + "\"}", false))
        .andRespond(withSuccess("{\"status\":\"cancelado\"}", MediaType.APPLICATION_JSON));
    assertThat(client.cancelInvoice("r1", "x".repeat(15))).contains("cancelado");
    server.reset();
    server
        .expect(requestTo(BASE + "/v2/nfe/r1"))
        .andRespond(withSuccess("{\"status\":\"cancelado\"}", MediaType.APPLICATION_JSON));
    assertThat(client.cancelInvoice("r1", "x".repeat(255))).contains("cancelado");
  }

  @Test
  @DisplayName("download: GET na URL base + caminho, Accept conforme o tipo, sem Authorization")
  void download() {
    server
        .expect(requestTo(BASE + "/arquivos/nf.xml"))
        .andExpect(method(HttpMethod.GET))
        .andExpect(header("Accept", "application/xml, */*"))
        .andRespond(withSuccess(new byte[] {1, 2}, MediaType.APPLICATION_XML));
    server
        .expect(requestTo(BASE + "/arquivos/danfe.pdf"))
        .andExpect(header("Accept", "application/pdf, */*"))
        .andRespond(withSuccess(new byte[] {3}, MediaType.APPLICATION_PDF));
    server
        .expect(requestTo(BASE + "/arquivos/qualquer"))
        .andExpect(header("Accept", "*/*, */*"))
        .andRespond(withSuccess(new byte[] {4}, MediaType.APPLICATION_OCTET_STREAM));

    assertThat(client.downloadFile("/arquivos/nf.xml", FocusFile.XML)).containsExactly(1, 2);
    assertThat(client.downloadFile("/arquivos/danfe.pdf", FocusFile.PDF)).containsExactly(3);
    assertThat(client.downloadFile("/arquivos/qualquer", FocusFile.ANY)).containsExactly(4);
    server.verify();
  }
}
