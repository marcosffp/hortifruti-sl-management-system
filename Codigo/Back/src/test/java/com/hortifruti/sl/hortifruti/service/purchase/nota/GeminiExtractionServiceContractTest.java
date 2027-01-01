package com.hortifruti.sl.hortifruti.service.purchase.nota;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.hortifruti.sl.hortifruti.dto.purchase.nota.NotaExtracaoResponse;
import com.hortifruti.sl.hortifruti.exception.purchase.GeminiExtractionException;
import java.io.IOException;
import java.math.BigDecimal;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.ExpectedCount;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Contrato do {@link GeminiExtractionService} contra a API do Gemini SIMULADA ({@link
 * MockRestServiceServer}): nenhuma chamada real. Escrito antes da extração do cliente HTTP para
 * {@code integration.gemini} e mantido sem alterar as asserções depois dela.
 */
class GeminiExtractionServiceContractTest {

  private static final String URL =
      "https://generativelanguage.googleapis.com/v1beta/models/modelo-teste:generateContent";
  private static final ObjectMapper MAPPER = new ObjectMapper();

  private static final String NOTA_OK =
      "[{\"cliente\":\"Mercado X\",\"data\":\"10/05/2025\",\"itens\":[{\"produtoLido\":\"Tomate\","
          + "\"quantidade\":2,\"unidade\":\"kg\",\"precoUnitario\":5.00,\"total\":10.00}],"
          + "\"totalGeral\":10.00}]";

  RestClient restClient;
  MockRestServiceServer server;
  GeminiExtractionService service;
  final NotaUploadService.ValidatedFile file =
      new NotaUploadService.ValidatedFile(new byte[] {1, 2, 3}, "image/png");

  @BeforeEach
  void setUp() {
    RestClient.Builder builder = RestClient.builder();
    server = MockRestServiceServer.bindTo(builder).build();
    restClient = builder.build();
    service = GeminiTestSupport.newService(restClient, MAPPER, "chave-teste", "modelo-teste");
  }

  private static String envelope(String text) {
    try {
      return MAPPER.writeValueAsString(
          MAPPER
              .createObjectNode()
              .set(
                  "candidates",
                  MAPPER
                      .createArrayNode()
                      .add(
                          MAPPER
                              .createObjectNode()
                              .set(
                                  "content",
                                  MAPPER
                                      .createObjectNode()
                                      .set(
                                          "parts",
                                          MAPPER
                                              .createArrayNode()
                                              .add(
                                                  MAPPER.createObjectNode().put("text", text)))))));
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  @Test
  @DisplayName(
      "POST na URL do modelo, com x-goog-api-key, JSON e corpo (prompt, inlineData, schema)")
  void requisicaoCorreta() throws Exception {
    AtomicReference<String> body = new AtomicReference<>();
    server
        .expect(requestTo(URL))
        .andExpect(method(HttpMethod.POST))
        .andExpect(header("x-goog-api-key", "chave-teste"))
        .andExpect(header("Content-Type", "application/json"))
        .andExpect(
            request ->
                body.set(
                    ((org.springframework.mock.http.client.MockClientHttpRequest) request)
                        .getBodyAsString()))
        .andRespond(withSuccess(envelope(NOTA_OK), MediaType.APPLICATION_JSON));

    NotaExtracaoResponse nota = service.extrairDeArquivoValidado(file);

    JsonNode sent = MAPPER.readTree(body.get());
    assertThat(sent.at("/contents/0/parts/0/text").asText()).contains("nota");
    assertThat(sent.at("/contents/0/parts/1/inlineData/mimeType").asText()).isEqualTo("image/png");
    assertThat(sent.at("/contents/0/parts/1/inlineData/data").asText()).isEqualTo("AQID");
    assertThat(sent.at("/generationConfig/responseMimeType").asText())
        .isEqualTo("application/json");
    assertThat(sent.at("/generationConfig/temperature").asDouble()).isZero();
    assertThat(sent.at("/generationConfig/responseSchema").isMissingNode()).isFalse();
    // conversão da resposta para o modelo interno
    assertThat(nota.cliente()).isEqualTo("Mercado X");
    assertThat(nota.itens()).hasSize(1);
    assertThat(nota.itens().get(0).unidade()).isEqualTo("KG");
    assertThat(nota.itens().get(0).quantidade()).isEqualByComparingTo(new BigDecimal("2"));
    assertThat(nota.totalGeral()).isEqualByComparingTo(new BigDecimal("10.00"));
    server.verify();
  }

  @Test
  @DisplayName("modo atento acrescenta o reforço ao prompt")
  void modoAtento() {
    AtomicReference<String> normal = new AtomicReference<>();
    AtomicReference<String> atento = new AtomicReference<>();
    server
        .expect(requestTo(URL))
        .andExpect(
            request ->
                normal.set(
                    ((org.springframework.mock.http.client.MockClientHttpRequest) request)
                        .getBodyAsString()))
        .andRespond(withSuccess(envelope(NOTA_OK), MediaType.APPLICATION_JSON));
    service.extrairMultiplasDeArquivoValidado(file, false);
    server.verify();
    server.reset();
    server
        .expect(requestTo(URL))
        .andExpect(
            request ->
                atento.set(
                    ((org.springframework.mock.http.client.MockClientHttpRequest) request)
                        .getBodyAsString()))
        .andRespond(withSuccess(envelope(NOTA_OK), MediaType.APPLICATION_JSON));
    service.extrairMultiplasDeArquivoValidado(file, true);
    assertThat(atento.get().length()).isGreaterThan(normal.get().length());
  }

  @Test
  @DisplayName("sem chave de API: falha antes de qualquer chamada HTTP")
  void semChave() {
    GeminiExtractionService semChave =
        GeminiTestSupport.newService(RestClient.create(), MAPPER, " ", "modelo-teste");
    assertThatThrownBy(() -> semChave.extrairDeArquivoValidado(file))
        .isInstanceOf(GeminiExtractionException.class)
        .hasMessage("Extração automática indisponível no momento (chave da API não configurada).");
  }

  @Test
  @DisplayName("503 é repetido e, se a nova tentativa funcionar, a extração conclui")
  void tentaNovamenteEm503() {
    server
        .expect(ExpectedCount.once(), requestTo(URL))
        .andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));
    server
        .expect(ExpectedCount.once(), requestTo(URL))
        .andRespond(withSuccess(envelope(NOTA_OK), MediaType.APPLICATION_JSON));

    assertThat(service.extrairDeArquivoValidado(file).cliente()).isEqualTo("Mercado X");
    server.verify();
  }

  @Test
  @DisplayName("503 em todas as tentativas: mensagem de IA sobrecarregada, causa preservada")
  void esgota503() {
    server
        .expect(ExpectedCount.times(3), requestTo(URL))
        .andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));

    assertThatThrownBy(() -> service.extrairDeArquivoValidado(file))
        .isInstanceOf(GeminiExtractionException.class)
        .hasMessage(
            "A IA de extração está sobrecarregada no momento. Cadastre manualmente ou tente"
                + " novamente em instantes.")
        .hasCauseInstanceOf(org.springframework.web.client.RestClientException.class);
    server.verify();
  }

  @Test
  @DisplayName("400/500 não são repetidos")
  void erroNaoTransitorioNaoRepete() {
    server
        .expect(ExpectedCount.once(), requestTo(URL))
        .andRespond(withStatus(HttpStatus.INTERNAL_SERVER_ERROR));

    assertThatThrownBy(() -> service.extrairDeArquivoValidado(file))
        .isInstanceOf(GeminiExtractionException.class)
        .hasMessage(
            "Não foi possível extrair os dados da nota no momento. Cadastre manualmente ou tente"
                + " novamente em instantes.");
    server.verify();
  }

  @Test
  @DisplayName("timeout/erro de rede não é repetido e vira a mensagem genérica, com causa")
  void timeout() {
    server
        .expect(ExpectedCount.once(), requestTo(URL))
        .andRespond(withException(new IOException("Read timed out")));

    assertThatThrownBy(() -> service.extrairDeArquivoValidado(file))
        .isInstanceOf(GeminiExtractionException.class)
        .hasMessage(
            "Não foi possível extrair os dados da nota no momento. Cadastre manualmente ou tente"
                + " novamente em instantes.")
        .hasRootCauseInstanceOf(IOException.class);
    server.verify();
  }

  @Test
  @DisplayName("respostas inválidas: corpo vazio, sem candidatos, texto vazio, JSON inválido")
  void respostasInvalidas() {
    assertFalha("", "Resposta vazia da API do Gemini.");
    assertFalha(
        "{\"candidates\":[]}", "A API do Gemini não retornou nenhum candidato de extração.");
    assertFalha(envelope(""), "A API do Gemini retornou uma resposta vazia.");
    assertFalha(
        envelope("isso não é json"), "Não foi possível interpretar a resposta da API do Gemini.");
  }

  private void assertFalha(String responseBody, String mensagem) {
    server.reset();
    server
        .expect(ExpectedCount.once(), requestTo(URL))
        .andRespond(withSuccess(responseBody, MediaType.APPLICATION_JSON));
    assertThatThrownBy(() -> service.extrairDeArquivoValidado(file))
        .isInstanceOf(GeminiExtractionException.class)
        .hasMessage(mensagem);
  }

  @Test
  @DisplayName(
      "partes marcadas como thought são ignoradas; texto final é a concatenação das demais")
  void ignoraThought() throws Exception {
    String corpo =
        "{\"candidates\":[{\"content\":{\"parts\":[{\"thought\":true,\"text\":\"pensando\"},"
            + "{\"text\":"
            + MAPPER.writeValueAsString(NOTA_OK.substring(0, 10))
            + "},{\"text\":"
            + MAPPER.writeValueAsString(NOTA_OK.substring(10))
            + "}]}}]}";
    server.expect(requestTo(URL)).andRespond(withSuccess(corpo, MediaType.APPLICATION_JSON));

    assertThat(service.extrairDeArquivoValidado(file).cliente()).isEqualTo("Mercado X");
  }

  @Test
  @DisplayName("lista vazia de notas: 'Nenhuma nota reconhecida na foto.'")
  void nenhumaNota() {
    server
        .expect(requestTo(URL))
        .andRespond(withSuccess(envelope("[]"), MediaType.APPLICATION_JSON));
    assertThatThrownBy(() -> service.extrairDeArquivoValidado(file))
        .isInstanceOf(GeminiExtractionException.class)
        .hasMessage("Nenhuma nota reconhecida na foto.");
  }

  @Test
  @DisplayName(
      "extração suspeita (itens sem quantidade/preço) refaz a leitura até o limite de qualidade")
  void extracaoSuspeitaRefaz() {
    String vazia = "[{\"cliente\":\"X\",\"itens\":[{\"produtoLido\":\"Tomate\"}]}]";
    GeminiExtractionService comQualidade =
        GeminiTestSupport.newService(restClient, MAPPER, "chave-teste", "modelo-teste", 2);
    server
        .expect(ExpectedCount.times(2), requestTo(URL))
        .andRespond(withSuccess(envelope(vazia), MediaType.APPLICATION_JSON));

    assertThat(comQualidade.extrairMultiplasDeArquivoValidado(file)).hasSize(1);
    server.verify();
  }
}
