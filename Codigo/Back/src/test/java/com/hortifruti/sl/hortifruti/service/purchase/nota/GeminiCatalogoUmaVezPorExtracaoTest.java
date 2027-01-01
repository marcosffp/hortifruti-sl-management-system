package com.hortifruti.sl.hortifruti.service.purchase.nota;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.hortifruti.sl.hortifruti.dto.purchase.nota.NotaExtracaoResponse;
import com.hortifruti.sl.hortifruti.model.product.FiscalProduct;
import com.hortifruti.sl.hortifruti.repository.product.FiscalProductRepository;
import com.hortifruti.sl.hortifruti.service.purchase.client.ClienteMatchingService;
import com.hortifruti.sl.hortifruti.service.purchase.tabelapreco.NotaPrecoOficialChecker;
import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.ObjectMapper;

/**
 * Etapa 3 (performance): extrair uma nota com N itens lia o catálogo inteiro ({@code
 * fiscal_products}) N vezes, uma por item. O catálogo deve ser lido UMA vez por extração,
 * independentemente do número de itens e de notas na imagem.
 */
class GeminiCatalogoUmaVezPorExtracaoTest {

  private static final String URL =
      "https://generativelanguage.googleapis.com/v1beta/models/modelo-teste:generateContent";
  private static final ObjectMapper MAPPER = new ObjectMapper();

  private static String item(String nome) {
    return "{\"produtoLido\":\""
        + nome
        + "\",\"quantidade\":2,\"unidade\":\"kg\",\"precoUnitario\":5.00,\"total\":10.00}";
  }

  private static String nota(int itens) {
    StringBuilder sb =
        new StringBuilder("{\"cliente\":\"Mercado X\",\"data\":\"10/05/2025\",\"itens\":[");
    for (int i = 0; i < itens; i++) {
      sb.append(i == 0 ? "" : ",").append(item("Tomate " + i));
    }
    return sb.append("],\"totalGeral\":").append(10 * itens).append(".00}").toString();
  }

  private String envelope(String texto) throws Exception {
    var parte = MAPPER.createObjectNode().put("text", texto);
    var content = MAPPER.createObjectNode().set("parts", MAPPER.createArrayNode().add(parte));
    var candidate = MAPPER.createObjectNode().set("content", content);
    return MAPPER.writeValueAsString(
        MAPPER.createObjectNode().set("candidates", MAPPER.createArrayNode().add(candidate)));
  }

  private int leiturasDoCatalogo(String json, FiscalProductRepository repo) throws Exception {
    when(repo.findAll())
        .thenReturn(
            List.of(
                FiscalProduct.builder()
                    .id(1L)
                    .code("1")
                    .description("TOMATE")
                    .unidadeComercial("KG")
                    .build()));
    ProdutoMatchingService produto = new ProdutoMatchingService(repo);
    ClienteMatchingService cliente = mock(ClienteMatchingService.class);
    when(cliente.buscarMelhorCandidato(any()))
        .thenReturn(new ClienteMatchingService.Resultado(null, null));
    ConversaoCaixaService conversao = mock(ConversaoCaixaService.class);
    when(conversao.converterSeNecessario(any(), any())).thenReturn(Optional.empty());

    RestClient.Builder restBuilder = RestClient.builder();
    MockRestServiceServer server = MockRestServiceServer.bindTo(restBuilder).build();
    RestClient rest = restBuilder.build();
    server
        .expect(requestTo(URL))
        .andRespond(withSuccess(envelope(json), MediaType.APPLICATION_JSON));
    GeminiExtractionService service =
        GeminiTestSupport.GEMINI_FACTORY.create(
            mock(NotaUploadService.class),
            produto,
            cliente,
            conversao,
            mock(NotaPrecoOficialChecker.class),
            MAPPER,
            rest,
            "chave-teste",
            "modelo-teste");
    ReflectionTestUtils.setField(service, "margemConsistencia", new BigDecimal("0.05"));
    ReflectionTestUtils.setField(service, "temperature", 0d);
    ReflectionTestUtils.setField(service, "maxTentativasQualidade", 1);
    ReflectionTestUtils.setField(service, "maxTentativas", 3);
    ReflectionTestUtils.setField(service, "esperaInicialMs", 1L);

    List<NotaExtracaoResponse> notas =
        service.extrairMultiplasDeArquivoValidado(
            new NotaUploadService.ValidatedFile(new byte[] {1}, "image/png"), false);
    assertThat(notas).isNotEmpty();
    return org.mockito.Mockito.mockingDetails(repo).getInvocations().stream()
        .filter(i -> i.getMethod().getName().equals("findAll"))
        .toList()
        .size();
  }

  @Test
  @DisplayName("nota com 6 itens lê o catálogo de produtos uma única vez")
  void catalogoLidoUmaVezEmNotaComVariosItens() throws Exception {
    FiscalProductRepository repo = mock(FiscalProductRepository.class);
    int leituras = leiturasDoCatalogo("[" + nota(6) + "]", repo);
    System.out.println(
        "PERF catálogo: nota de 6 itens => " + leituras + " leituras de fiscal_products");
    assertThat(leituras).isEqualTo(1);
    verify(repo, times(1)).findAll();
  }

  @Test
  @DisplayName("duas notas na mesma imagem também leem o catálogo uma única vez")
  void catalogoLidoUmaVezEmVariasNotas() throws Exception {
    FiscalProductRepository repo = mock(FiscalProductRepository.class);
    int leituras = leiturasDoCatalogo("[" + nota(3) + "," + nota(4) + "]", repo);
    System.out.println("PERF catálogo: 2 notas (3+4 itens) => " + leituras + " leituras");
    assertThat(leituras).isEqualTo(1);
  }
}
