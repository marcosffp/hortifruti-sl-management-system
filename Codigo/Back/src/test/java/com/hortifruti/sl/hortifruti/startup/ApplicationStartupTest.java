package com.hortifruti.sl.hortifruti.startup;

import static org.assertj.core.api.Assertions.assertThat;

import com.hortifruti.sl.hortifruti.HortifrutiSlApplication;
import com.hortifruti.sl.hortifruti.integration.sicoob.EgressIpLogger;
import com.hortifruti.sl.hortifruti.service.operation.ExternalOperationReconciler;
import com.hortifruti.sl.hortifruti.support.BancoMysql;
import com.hortifruti.sl.hortifruti.support.ProductionLikeEnvironment;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.filter.annotation.TypeExcludeFilters;
import org.springframework.context.ApplicationContext;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.util.AopTestUtils;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;
import org.testcontainers.junit.jupiter.Testcontainers;

/**
 * Inicialização COMPLETA da aplicação (component scan, injeção, beans, Flyway, Hibernate).
 *
 * <p><b>Origem do esquema.</b> {@code src/test/resources/schema/schema-producao-2026-12-15.sql}:
 * cópia REAL do esquema de produção (SHOW CREATE TABLE) após as migrations V1..V27. O teste
 * reproduz o deploy de produção: carrega esse esquema, marca a baseline do Flyway na versão 27 (o
 * estado do histórico em produção) e deixa o Flyway REAL da aplicação aplicar as pendentes
 * (V28..V38). Em seguida o Hibernate valida as entidades contra o resultado ({@code
 * ddl-auto=validate}, do perfil {@code prod}).
 *
 * <p><b>O que NÃO é contornado:</b> o Flyway está ligado, nenhuma migration foi alterada, a V23 não
 * é executada (banco "vazio" não é o cenário de produção; ela já consta como aplicada pela
 * baseline), e nenhuma configuração de produção foi modificada. O perfil {@code prod} é usado com
 * valores FICTÍCIOS para segredos/URLs (fornecidos só aqui), com o PFX gerado na hora.
 *
 * <p><b>O que é substituído:</b> apenas {@link EgressIpLogger} (consulta um serviço externo de IP
 * no {@code ApplicationReadyEvent}); nenhum bean de negócio é mockado.
 *
 * <p><b>Limites:</b> não prova nada sobre Focus/Sicoob/R2/Google reais (URLs fictícias, sem rede);
 * não exercita requisições HTTP reais nem autenticação.
 */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(classes = HortifrutiSlApplication.class)
@ActiveProfiles("prod")
@TypeExcludeFilters(ProductionLikeEnvironment.SemClassesDeTeste.class)
class ApplicationStartupTest {

  private static final Path ENDPOINTS_GOLDEN =
      Path.of("src", "test", "resources", "startup", "endpoints.txt");

  static final BancoMysql mysql = BancoMysql.novo();

  @MockitoBean EgressIpLogger egressIpLogger;

  @Autowired ApplicationContext context;
  @Autowired Environment environment;
  @Autowired JdbcTemplate jdbc;
  @Autowired DataSource dataSource;

  @Autowired
  @org.springframework.beans.factory.annotation.Qualifier("requestMappingHandlerMapping")
  RequestMappingHandlerMapping handlerMapping;

  @DynamicPropertySource
  static void configurar(DynamicPropertyRegistry registry) throws Exception {
    ProductionLikeEnvironment.registrar(registry, mysql);
  }

  @Test
  void contextoSobeComPerfilProdEFlywayLigado() {
    assertThat(environment.getActiveProfiles()).containsExactly("prod");
    assertThat(environment.getProperty("spring.flyway.enabled")).isEqualTo("true");
    assertThat(environment.getProperty("spring.jpa.hibernate.ddl-auto")).isEqualTo("validate");
    // G6-03: produção nunca baselina sozinha (o histórico já existe; sem ele, o boot deve falhar).
    assertThat(environment.getProperty("spring.flyway.baseline-on-migrate")).isEqualTo("false");
    // Se chegou aqui, component scan + injeção + criação de TODOS os beans + validate funcionaram.
    assertThat(context.getBeanDefinitionCount()).isGreaterThan(300);
  }

  @Test
  void flywayAplicouAsMigrationsPendentesSobreOEsquemaDeProducao() {
    List<Map<String, Object>> historico =
        jdbc.queryForList(
            "select version, type, success from flyway_schema_history order by installed_rank");
    assertThat(historico.get(0)).containsEntry("version", "27").containsEntry("type", "BASELINE");
    List<String> aplicadas =
        historico.stream()
            .filter(l -> "SQL".equals(l.get("type")))
            .peek(l -> assertThat(l.get("success")).isIn(true, 1, (short) 1, 1L))
            .map(l -> (String) l.get("version"))
            .collect(Collectors.toList());
    assertThat(aplicadas)
        .containsExactly(
            "28", "29", "30", "31", "32", "33", "34", "35", "36", "37", "38", "39", "40");
    assertThat(jdbc.queryForObject("select count(*) from external_operation", Integer.class))
        .isNotNull();
  }

  @Test
  void agendamentosAtivosNaoIncluemRecuperacaoDeOperacoesExternas() {
    var tarefas =
        context
            .getBean(org.springframework.scheduling.config.ScheduledTaskHolder.class)
            .getScheduledTasks()
            .stream()
            .map(tarefa -> tarefa.getTask().toString())
            .toList();

    // os demais agendamentos seguem ativos...
    assertThat(tarefas)
        .anyMatch(n -> n.contains("RateLimitingFilter"))
        .anyMatch(n -> n.contains("RefreshTokenCleanupService"));
    // ...e nada varre operações externas em segundo plano
    assertThat(tarefas).noneMatch(n -> n.contains("service.operation"));
    assertThat(context.getBeanNamesForType(ExternalOperationReconciler.class)).isNotEmpty();
    assertThat(context.containsBean("externalOperationRecoveryJob")).isFalse();
  }

  @Test
  void beansDeNegocioCriticosForamCriadosEFiados() throws Exception {
    for (String nome :
        List.of(
            "com.hortifruti.sl.hortifruti.service.invoice.IssueInvoice",
            "com.hortifruti.sl.hortifruti.service.invoice.InvoiceService",
            "com.hortifruti.sl.hortifruti.service.billet.BilletService",
            "com.hortifruti.sl.hortifruti.service.billet.BilletFileStorageService",
            "com.hortifruti.sl.hortifruti.service.billing.CombinedScoreCancellationService",
            "com.hortifruti.sl.hortifruti.service.purchase.combinedscore.CombinedScorePhotoFileStorageService",
            "com.hortifruti.sl.hortifruti.service.billing.CombinedScoreHardDeleteService",
            "com.hortifruti.sl.hortifruti.controller.billing.CombinedScoreCancellationController",
            "com.hortifruti.sl.hortifruti.service.operation.ExternalOperationAdminService",
            "com.hortifruti.sl.hortifruti.service.operation.OperatorAlertService",
            "com.hortifruti.sl.hortifruti.service.storage.R2StorageService",
            "com.hortifruti.sl.hortifruti.service.migration.LegacyStorageMigrationService",
            "com.hortifruti.sl.hortifruti.integration.focus.FocusNfeApiClient",
            "com.hortifruti.sl.hortifruti.integration.sicoob.BilletHttpClient",
            // Etapa 2.5: serviços de autenticação/dispositivo e dados iniciais agora fora de config
            "com.hortifruti.sl.hortifruti.service.user.Auth",
            "com.hortifruti.sl.hortifruti.service.user.LoginProtectionService",
            "com.hortifruti.sl.hortifruti.service.user.RefreshTokenService",
            "com.hortifruti.sl.hortifruti.service.user.RefreshTokenCleanupService",
            "com.hortifruti.sl.hortifruti.service.device.DispositivoVinculadoService",
            "com.hortifruti.sl.hortifruti.service.bootstrap.InitialDataInitializer",
            "com.hortifruti.sl.hortifruti.service.bootstrap.FiscalProductInitializer",
            "com.hortifruti.sl.hortifruti.config.Base64FilesInitializer",
            "com.hortifruti.sl.hortifruti.websocket.RealtimeWebSocketHandler",
            "com.hortifruti.sl.hortifruti.websocket.AuthHandshakeInterceptor")) {
      assertThat(context.getBean(Class.forName(nome))).as(nome).isNotNull();
    }
  }

  /**
   * ACHADO (Etapa 2): o Spring MVC NÃO usa o {@code ObjectMapper} Jackson 2 de {@code
   * config.JacksonConfig}. No Spring Boot 4 o conversor JSON é o {@code
   * JacksonJsonHttpMessageConverter} (Jackson 3, {@code tools.jackson}) com o {@code JsonMapper}
   * auto-configurado ({@code spring.jackson.*}). O bean Jackson 2 só serve a quem o injeta
   * (clientes de integração, registry do WebSocket). Estes testes fixam isso para ninguém assumir
   * que mexer em {@code JacksonConfig} altera o JSON da API.
   */
  @Test
  void mvcSerializaComJackson3EONaoComOMapperDeJacksonConfig() {
    var adapter =
        context.getBean(
            org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerAdapter
                .class);
    var jsons =
        adapter.getMessageConverters().stream()
            .map(c -> c.getClass().getName())
            .filter(n -> n.contains("Jackson") && n.contains("Json"))
            .toList();
    assertThat(jsons)
        .containsExactly("org.springframework.http.converter.json.JacksonJsonHttpMessageConverter")
        .doesNotContain(
            "org.springframework.http.converter.json.MappingJackson2HttpMessageConverter");
    assertThat(context.getBean(tools.jackson.databind.json.JsonMapper.class)).isNotNull();
    // o JsonMapper do Boot continua sendo o único JsonMapper e o mapper primário do contexto
    assertThat(context.getBeansOfType(tools.jackson.databind.json.JsonMapper.class))
        .containsOnlyKeys("jacksonJsonMapper");
    assertThat(context.getBean(tools.jackson.databind.ObjectMapper.class))
        .isSameAs(context.getBean(tools.jackson.databind.json.JsonMapper.class));
    assertThat(context.getBean("integrationObjectMapper"))
        .isNotSameAs(context.getBean(tools.jackson.databind.json.JsonMapper.class))
        .isNotInstanceOf(tools.jackson.databind.json.JsonMapper.class);
  }

  record AmostraJson(
      java.time.LocalDate dia,
      java.time.LocalDateTime hora,
      java.time.Instant instante,
      java.time.ZonedDateTime zonada,
      java.util.Date legado,
      String nulo,
      java.math.BigDecimal valor,
      com.hortifruti.sl.hortifruti.model.Role papel) {}

  static class BeanVazio {}

  /** JSON EXATO produzido hoje pelo mapper do MVC (o contrato com o frontend). */
  @Test
  void jsonDoMvcParaDatasEnumsNulosERecordsEOContratoCongelado() throws Exception {
    var mvc = context.getBean(tools.jackson.databind.json.JsonMapper.class);
    var amostra =
        new AmostraJson(
            java.time.LocalDate.of(2026, 12, 15),
            java.time.LocalDateTime.of(2026, 12, 15, 10, 30, 5),
            java.time.Instant.parse("2026-12-15T13:30:05Z"),
            java.time.ZonedDateTime.of(
                2026, 12, 15, 10, 30, 5, 0, java.time.ZoneOffset.ofHours(-3)),
            java.util.Date.from(java.time.Instant.parse("2026-12-15T13:30:05Z")),
            null,
            new java.math.BigDecimal("12.50"),
            com.hortifruti.sl.hortifruti.model.Role.MANAGER);

    assertThat(mvc.writeValueAsString(amostra))
        .isEqualTo(
            "{\"dia\":\"2026-12-15\",\"hora\":\"2026-12-15T10:30:05\","
                + "\"instante\":\"2026-12-15T13:30:05Z\","
                + "\"zonada\":\"2026-12-15T10:30:05-03:00\",\"legado\":\"15/12/2026\","
                + "\"nulo\":null,\"valor\":12.50,\"papel\":\"MANAGER\"}");
    assertThat(mvc.writeValueAsString(new BeanVazio())).isEqualTo("{}");
    assertThat(
            mvc.readValue(
                "{\"codigo\":\"123456\",\"campoNovo\":{\"x\":1}}",
                com.hortifruti.sl.hortifruti.dto.device.ConfirmarPareamentoRequest.class))
        .isEqualTo(
            new com.hortifruti.sl.hortifruti.dto.device.ConfirmarPareamentoRequest("123456", null));
  }

  /**
   * Diferenças conhecidas entre o mapper do MVC (Jackson 3) e o bean Jackson 2: SÓ {@code
   * java.util.Date} (MVC: {@code dd/MM/yyyy} por {@code spring.jackson.date-format}) e a
   * profundidade máxima de escrita (MVC 500; Jackson 2 bean 2000, usada por respostas externas
   * profundas lidas pelos clientes de integração). Todo o resto é idêntico.
   */
  @Test
  void diferencasEntreOMapperDoMvcEOBeanJackson2SaoSoDateEProfundidade() throws Exception {
    var m3 = context.getBean(tools.jackson.databind.json.JsonMapper.class);
    var m2 = context.getBean("integrationObjectMapper", tools.jackson.databind.ObjectMapper.class);
    var data = java.util.Date.from(java.time.Instant.parse("2026-12-15T13:30:05Z"));

    assertThat(m3.writeValueAsString(data)).isEqualTo("\"15/12/2026\"");
    assertThat(m2.writeValueAsString(data)).isEqualTo("\"2026-12-15T13:30:05.000+00:00\"");
    assertThat(m3.tokenStreamFactory().streamWriteConstraints().getMaxNestingDepth())
        .isEqualTo(500);
    assertThat(m2.tokenStreamFactory().streamWriteConstraints().getMaxNestingDepth())
        .isEqualTo(2000);
  }

  private org.springframework.test.web.servlet.MockMvc mockMvc() {
    return org.springframework.test.web.servlet.setup.MockMvcBuilders.webAppContextSetup(
            (org.springframework.web.context.WebApplicationContext) context)
        .build();
  }

  /**
   * Resposta HTTP real (controller + conversor + contexto completo): datas ISO e nulos presentes.
   */
  @Test
  void respostaHttpDoMvcTemDataIsoENuloPresente() throws Exception {
    // usa o gerente criado na subida (FK de dispositivos_vinculados.user_id)
    long adminId = jdbc.queryForObject("select id from users where username='admin'", Long.class);
    var user =
        com.hortifruti.sl.hortifruti.model.User.builder()
            .id(adminId)
            .username("fictício")
            .role(com.hortifruti.sl.hortifruti.model.Role.MANAGER)
            .build();
    context
        .getBean(
            com.hortifruti.sl.hortifruti.repository.device.DispositivoVinculadoRepository.class)
        .save(
            com.hortifruti.sl.hortifruti.model.device.DispositivoVinculado.builder()
                .tokenHash("h".repeat(64))
                .userId(adminId)
                .nomeDispositivo("Celular de teste")
                .build());
    var auth =
        new org.springframework.security.authentication.UsernamePasswordAuthenticationToken(
            user, null, user.getAuthorities());
    org.springframework.security.core.context.SecurityContextHolder.getContext()
        .setAuthentication(auth);
    try {
      String corpo =
          mockMvc()
              .perform(
                  org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(
                      "/api/dispositivos"))
              .andExpect(
                  org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk())
              .andExpect(
                  org.springframework.test.web.servlet.result.MockMvcResultMatchers.content()
                      .contentTypeCompatibleWith("application/json"))
              .andReturn()
              .getResponse()
              .getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
      assertThat(corpo)
          .matches(
              "\\[\\{\"id\":\\d+,\"nome\":\"Celular de teste\","
                  + "\"pareadoEm\":\"\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}(\\.\\d+)?\","
                  + "\"ultimoUsoEm\":null\\}\\]");
    } finally {
      org.springframework.security.core.context.SecurityContextHolder.clearContext();
    }
  }

  /** Requisição HTTP real: campo desconhecido é ignorado (não vira 400 de desserialização). */
  @Test
  void requisicaoHttpIgnoraCampoDesconhecidoEValidaOCorpo() throws Exception {
    var post =
        org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(
                "/api/dispositivos/pareamento/confirmar")
            .contentType("application/json");
    // campo extra + código inexistente: chega ao service (DispositivoException), não falha no JSON
    var status =
        mockMvc()
            .perform(post.content("{\"codigo\":\"123456\",\"campoNovo\":true}"))
            .andReturn()
            .getResponse();
    assertThat(status.getStatus()).isNotEqualTo(415).isNotEqualTo(500);
    assertThat(status.getContentAsString(java.nio.charset.StandardCharsets.UTF_8))
        .contains("Código de pareamento inválido ou expirado");

    // validação do corpo continua valendo (padrão de 6 dígitos)
    var invalido =
        mockMvc()
            .perform(
                org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(
                        "/api/dispositivos/pareamento/confirmar")
                    .contentType("application/json")
                    .content("{\"codigo\":\"abc\"}"))
            .andReturn()
            .getResponse();
    assertThat(invalido.getStatus()).isEqualTo(400);
    assertThat(invalido.getContentAsString(java.nio.charset.StandardCharsets.UTF_8))
        .contains("Código de pareamento inválido.");
  }

  // ---- Etapa 2.5: configuração e infraestrutura transversal ---------------------------------

  /** Filtros de segurança continuam na cadeia, na mesma composição (não são transparentes). */
  @Test
  void cadeiaDeSegurancaMantemOsFiltrosDeAutenticacaoEDispositivo() {
    List<Class<?>> filtros =
        context
            .getBeansOfType(org.springframework.security.web.SecurityFilterChain.class)
            .values()
            .stream()
            .flatMap(c -> c.getFilters().stream())
            .<Class<?>>map(Object::getClass)
            .toList();
    assertThat(filtros)
        .contains(
            com.hortifruti.sl.hortifruti.config.auth.SecurityFilter.class,
            com.hortifruti.sl.hortifruti.config.auth.DeviceTokenAuthFilter.class,
            com.hortifruti.sl.hortifruti.config.auth.RateLimitingFilter.class);
  }

  /** O filtro de dispositivo recebe, pela porta de config, o service real de dispositivos. */
  @Test
  void validadorDeTokenDeDispositivoEOServiceDeDispositivosVinculados() {
    assertThat(
            context.getBeansOfType(
                com.hortifruti.sl.hortifruti.config.auth.DeviceTokenValidator.class))
        .hasSize(1)
        .allSatisfy(
            (nome, bean) ->
                assertThat(bean)
                    .isInstanceOf(
                        com.hortifruti.sl.hortifruti.service.device.DispositivoVinculadoService
                            .class));
  }

  /** O ObjectMapper global continua sendo o único, vindo de config.JacksonConfig. */
  @Test
  void objectMapperGlobalVemDeConfigJacksonConfigEMantemOFormatoDeData() throws Exception {
    var mappers = context.getBeansOfType(tools.jackson.databind.ObjectMapper.class);
    assertThat(mappers).containsOnlyKeys("jacksonJsonMapper", "integrationObjectMapper");
    assertThat(
            ((org.springframework.beans.factory.support.BeanDefinitionRegistry)
                    context.getAutowireCapableBeanFactory())
                .getBeanDefinition("integrationObjectMapper")
                .getFactoryBeanName())
        .isEqualTo("jacksonConfig");
    assertThat(
            mappers
                .get("integrationObjectMapper")
                .writeValueAsString(java.time.LocalDate.of(2026, 1, 1)))
        .isEqualTo("\"2026-01-01\"");
  }

  /**
   * Etapa 7: cada consumidor do mapper de integração recebe o bean {@code integrationObjectMapper}
   * (e não o JsonMapper do MVC). Não basta compilar: sem o {@code @Qualifier} o Spring injetaria o
   * mapper primário do Boot em silêncio.
   */
  @Test
  void consumidoresDoMapperDeIntegracaoRecebemOBeanQualificado() throws Exception {
    var integracao = context.getBean("integrationObjectMapper");
    var mvc = context.getBean(tools.jackson.databind.json.JsonMapper.class);
    String base = "com.hortifruti.sl.hortifruti.";
    for (String nome :
        java.util.List.of(
            "integration.bb.BBExtratoClient",
            "integration.bb.BBToken",
            "integration.sicoob.BilletHttpClient",
            "integration.sicoob.SicoobExtratoClient",
            "integration.sicoob.SicoobToken",
            "service.finance.StatementImportOperationService",
            "service.invoice.annulment.AnnulmentStatusUpdater",
            "service.invoice.annulment.InvoiceAnnulmentService",
            "service.invoice.FiscalNoteFocusNfeClient",
            "service.notification.NotificationOperationService",
            "service.operation.IdempotentOperationService",
            "service.purchase.nota.CapturaExtracaoAsyncService",
            "service.purchase.nota.CapturaNotaPendenteService",
            "service.purchase.nota.GeminiExtractionService",
            "service.realtime.RealtimeNotificationRegistry")) {
      Class<?> tipo = Class.forName(base + nome);
      Object bean = context.getBean(tipo);
      Object alvo = AopTestUtils.getUltimateTargetObject(bean);
      var campos =
          java.util.Arrays.stream(alvo.getClass().getDeclaredFields())
              .filter(f -> tools.jackson.databind.ObjectMapper.class.equals(f.getType()))
              .toList();
      assertThat(campos).as(nome + " tem exatamente um campo ObjectMapper").hasSize(1);
      campos.get(0).setAccessible(true);
      Object injetado = campos.get(0).get(alvo);
      assertThat(injetado).as(nome).isSameAs(integracao).isNotSameAs(mvc);
    }
  }

  /** /ws/realtime segue registrado, com o interceptor de handshake por ticket. */
  @Test
  void endpointWebSocketRealtimeEstaRegistradoComInterceptorDeTicket() {
    var mapeamentos =
        context
            .getBeansOfType(org.springframework.web.servlet.handler.SimpleUrlHandlerMapping.class)
            .values();
    Object handler =
        mapeamentos.stream()
            .map(m -> m.getUrlMap().get("/ws/realtime"))
            .filter(java.util.Objects::nonNull)
            .findFirst()
            .orElse(null);
    assertThat(handler)
        .isInstanceOf(
            org.springframework.web.socket.server.support.WebSocketHttpRequestHandler.class);
    var interceptors =
        ((org.springframework.web.socket.server.support.WebSocketHttpRequestHandler) handler)
            .getHandshakeInterceptors();
    assertThat(interceptors)
        .anyMatch(
            i -> i instanceof com.hortifruti.sl.hortifruti.websocket.AuthHandshakeInterceptor);
  }

  /** Decodificar segredos -> dados iniciais -> catálogo fiscal, como antes. */
  @Test
  void runnersDeInicializacaoRodamNaOrdemOriginal() {
    List<String> ordem =
        context.getBeansOfType(org.springframework.boot.CommandLineRunner.class).values().stream()
            .sorted(org.springframework.core.annotation.AnnotationAwareOrderComparator.INSTANCE)
            .map(r -> r.getClass().getSimpleName())
            .filter(
                n ->
                    List.of(
                            "Base64FilesInitializer",
                            "InitialDataInitializer",
                            "FiscalProductInitializer")
                        .contains(n))
            .toList();
    assertThat(ordem)
        .containsExactly(
            "Base64FilesInitializer", "InitialDataInitializer", "FiscalProductInitializer");
  }

  /**
   * Dados iniciais em banco REAL (MySQL 9.7 descartável): o perfil prod cria UM gerente com troca
   * de senha obrigatória, o catálogo de exemplo e o frete padrão; reexecutar não duplica nada.
   */
  @Test
  void dadosIniciaisSaoCriadosEReexecucaoEhIdempotente() throws Exception {
    Integer usuarios = jdbc.queryForObject("select count(*) from users", Integer.class);
    assertThat(usuarios).isEqualTo(1);
    Map<String, Object> admin =
        jdbc.queryForMap("select username, role, must_change_password from users");
    assertThat(admin).containsEntry("username", "admin").containsEntry("role", "MANAGER");
    assertThat(admin.get("must_change_password")).isIn(true, 1, 1L);
    Integer produtos = jdbc.queryForObject("select count(*) from products", Integer.class);
    Integer frete = jdbc.queryForObject("select count(*) from freight_config", Integer.class);
    assertThat(produtos).isEqualTo(27);
    assertThat(frete).isEqualTo(1);

    context
        .getBean(com.hortifruti.sl.hortifruti.service.bootstrap.InitialDataInitializer.class)
        .run();
    context
        .getBean(com.hortifruti.sl.hortifruti.service.bootstrap.FiscalProductInitializer.class)
        .run();

    assertThat(jdbc.queryForObject("select count(*) from users", Integer.class)).isEqualTo(1);
    assertThat(jdbc.queryForObject("select count(*) from products", Integer.class)).isEqualTo(27);
    assertThat(jdbc.queryForObject("select count(*) from freight_config", Integer.class))
        .isEqualTo(1);
  }

  /**
   * Contrato de rotas: TODAS as combinações método+caminho registradas no Spring MVC. Serve de
   * prova de que mover controllers/services não altera a API. Para regerar de propósito: {@code
   * -Dendpoints.update=true}.
   */
  @Test
  void rotasRegistradasSaoAsMesmasDoContratoCongelado() throws IOException {
    List<String> atuais =
        handlerMapping.getHandlerMethods().keySet().stream()
            .map(ApplicationStartupTest::rotulo)
            .sorted()
            .collect(Collectors.toList());
    if (Boolean.getBoolean("endpoints.update")) {
      Files.createDirectories(ENDPOINTS_GOLDEN.getParent());
      Files.write(ENDPOINTS_GOLDEN, atuais);
    }
    assertThat(ENDPOINTS_GOLDEN).exists();
    assertThat(atuais).containsExactlyElementsOf(Files.readAllLines(ENDPOINTS_GOLDEN));
  }

  private static String rotulo(RequestMappingInfo info) {
    String metodos =
        info.getMethodsCondition().getMethods().stream()
            .map(Enum::name)
            .sorted()
            .collect(Collectors.joining(","));
    String caminhos =
        info.getPathPatternsCondition() == null
            ? ""
            : info.getPathPatternsCondition().getPatterns().stream()
                .map(Object::toString)
                .sorted()
                .collect(Collectors.joining(","));
    return (metodos.isEmpty() ? "*" : metodos) + " " + caminhos;
  }
}
