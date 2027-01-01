package com.hortifruti.sl.hortifruti.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;

import com.hortifruti.sl.hortifruti.HortifrutiSlApplication;
import com.hortifruti.sl.hortifruti.integration.sicoob.EgressIpLogger;
import com.hortifruti.sl.hortifruti.support.BancoMysql;
import com.hortifruti.sl.hortifruti.support.ProductionLikeEnvironment;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.filter.annotation.TypeExcludeFilters;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.testcontainers.junit.jupiter.Testcontainers;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Contrato do documento OpenAPI gerado pelo springdoc, com a aplicação inteira de pé (perfil {@code
 * prod} fictício, MySQL real). Em {@code hml}/{@code prod} a documentação é DESLIGADA por
 * propriedade ({@code springdoc.api-docs.enabled=false}); aqui ela é ligada só para este teste, que
 * existe para que uma troca de versão do springdoc/swagger-core não quebre a geração em silêncio.
 *
 * <p>Verifica: {@code /v3/api-docs} (JSON válido, versão, metadados, esquema de segurança do {@code
 * SwaggerConfig}, operações dos controllers, schemas dos DTOs com Bean Validation), a configuração
 * do Swagger UI e a entrega da interface. Compatível com o Jackson 2 usado pelo projeto.
 */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(
    classes = HortifrutiSlApplication.class,
    properties = {"springdoc.api-docs.enabled=true", "springdoc.swagger-ui.enabled=true"})
@ActiveProfiles("prod")
@TypeExcludeFilters(ProductionLikeEnvironment.SemClassesDeTeste.class)
class OpenApiDocsContractTest {

  static final BancoMysql mysql = BancoMysql.novo();

  @MockitoBean EgressIpLogger egressIpLogger;

  @DynamicPropertySource
  static void configurar(DynamicPropertyRegistry registry) throws Exception {
    ProductionLikeEnvironment.registrar(registry, mysql);
  }

  @Autowired WebApplicationContext context;

  private final ObjectMapper json = new ObjectMapper();
  private MockMvc mvc;

  @BeforeEach
  void setUp() {
    mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
  }

  private JsonNode apiDocs() throws Exception {
    MvcResult r = mvc.perform(MockMvcRequestBuilders.get("/v3/api-docs")).andReturn();
    assertThat(r.getResponse().getStatus()).isEqualTo(200);
    assertThat(r.getResponse().getContentType()).contains("json");
    return json.readTree(r.getResponse().getContentAsString(StandardCharsets.UTF_8));
  }

  @Test
  @DisplayName("/v3/api-docs responde 200 sem autenticação, com OpenAPI 3.x e metadados do projeto")
  void documentoBasico() throws Exception {
    JsonNode doc = apiDocs();

    assertThat(doc.path("openapi").asText()).startsWith("3.");
    assertThat(doc.path("info").path("title").asText()).isEqualTo("Hortifruti SL API");
    assertThat(doc.path("info").path("version").asText()).isEqualTo("1.0.0");
  }

  @Test
  @DisplayName("Esquema de segurança bearerAuth (JWT) e requisito global do SwaggerConfig")
  void esquemaDeSeguranca() throws Exception {
    JsonNode doc = apiDocs();

    JsonNode bearer = doc.path("components").path("securitySchemes").path("bearerAuth");
    assertThat(bearer.path("type").asText()).isEqualTo("http");
    assertThat(bearer.path("scheme").asText()).isEqualTo("bearer");
    assertThat(bearer.path("bearerFormat").asText()).isEqualTo("JWT");
    assertThat(doc.path("security").toString()).contains("bearerAuth");
  }

  @Test
  @DisplayName("Os controllers aparecem como operações (paths e métodos HTTP)")
  void operacoesDosControllers() throws Exception {
    JsonNode paths = apiDocs().path("paths");

    List<String> operacoes = new ArrayList<>();
    paths
        .properties()
        .forEach(
            p ->
                p.getValue()
                    .properties()
                    .forEach(
                        m ->
                            operacoes.add(m.getKey().toUpperCase(Locale.ROOT) + " " + p.getKey())));

    assertThat(operacoes).hasSizeGreaterThanOrEqualTo(100);
    assertThat(operacoes).contains("GET /products", "POST /products", "DELETE /products/{id}");
    assertThat(operacoes).anyMatch(o -> o.startsWith("POST /auth"));
  }

  @Test
  @DisplayName("Schemas dos DTOs trazem os campos e a obrigatoriedade do Bean Validation")
  void schemasDosDtos() throws Exception {
    JsonNode schemas = apiDocs().path("components").path("schemas");

    JsonNode produto = schemas.path("ProductRequest");
    assertThat(produto.isMissingNode()).as("schema ProductRequest").isFalse();
    assertThat(produto.path("properties").has("name")).isTrue();
    assertThat(produto.path("properties").has("temperatureCategory")).isTrue();
    assertThat(produto.path("properties").has("peakSalesMonths")).isTrue();
    List<String> obrigatorios = new ArrayList<>();
    produto.path("required").forEach(n -> obrigatorios.add(n.asText()));
    assertThat(obrigatorios).contains("name", "temperatureCategory");
    assertThat(produto.path("properties").path("name").path("maxLength").asInt()).isEqualTo(100);

    JsonNode transacao = schemas.path("TransactionRequest");
    assertThat(transacao.isMissingNode()).as("schema TransactionRequest").isFalse();
    assertThat(transacao.path("properties").has("amount")).isTrue();
  }

  @Test
  @DisplayName("Configuração do Swagger UI aponta para /v3/api-docs")
  void configuracaoDoSwaggerUi() throws Exception {
    MvcResult r =
        mvc.perform(MockMvcRequestBuilders.get("/v3/api-docs/swagger-config")).andReturn();

    assertThat(r.getResponse().getStatus()).isEqualTo(200);
    JsonNode cfg = json.readTree(r.getResponse().getContentAsString(StandardCharsets.UTF_8));
    assertThat(cfg.path("url").asText()).isEqualTo("/v3/api-docs");
  }

  @Test
  @DisplayName("Swagger UI é entregue em /swagger-ui/index.html")
  void swaggerUiEntregue() throws Exception {
    MvcResult r = mvc.perform(MockMvcRequestBuilders.get("/swagger-ui/index.html")).andReturn();

    assertThat(r.getResponse().getStatus()).isEqualTo(200);
    assertThat(r.getResponse().getContentAsString(StandardCharsets.UTF_8))
        .containsIgnoringCase("swagger");
  }
}
