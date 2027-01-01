package com.hortifruti.sl.hortifruti.config.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;

import com.hortifruti.sl.hortifruti.controller.billet.BilletController;
import com.hortifruti.sl.hortifruti.controller.invoice.InvoiceController;
import com.hortifruti.sl.hortifruti.controller.purchase.ClientController;
import com.hortifruti.sl.hortifruti.controller.purchase.CombinedScoreController;
import com.hortifruti.sl.hortifruti.controller.purchase.NotaController;
import com.hortifruti.sl.hortifruti.controller.user.UserController;
import com.hortifruti.sl.hortifruti.exception.GlobalExceptionHandler;
import com.hortifruti.sl.hortifruti.service.billet.BilletService;
import com.hortifruti.sl.hortifruti.service.billing.CombinedScoreCancellationService;
import com.hortifruti.sl.hortifruti.service.invoice.InvoiceService;
import com.hortifruti.sl.hortifruti.service.invoice.IssueInvoiceWithBilletService;
import com.hortifruti.sl.hortifruti.service.invoice.annulment.InvoiceAnnulmentService;
import com.hortifruti.sl.hortifruti.service.purchase.client.ClientService;
import com.hortifruti.sl.hortifruti.service.purchase.combinedscore.CombinedScoreClientChangeService;
import com.hortifruti.sl.hortifruti.service.purchase.combinedscore.CombinedScorePhotoService;
import com.hortifruti.sl.hortifruti.service.purchase.combinedscore.CombinedScoreRecalculationService;
import com.hortifruti.sl.hortifruti.service.purchase.combinedscore.CombinedScoreService;
import com.hortifruti.sl.hortifruti.service.purchase.nota.CapturaNotaPendenteService;
import com.hortifruti.sl.hortifruti.service.purchase.nota.GeminiExtractionService;
import com.hortifruti.sl.hortifruti.service.purchase.nota.NotaUploadService;
import com.hortifruti.sl.hortifruti.service.purchase.tabelapreco.NotaPrecoOficialChecker;
import com.hortifruti.sl.hortifruti.service.user.UserService;
import jakarta.servlet.Filter;
import jakarta.servlet.FilterChain;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpMethod;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.springframework.test.context.web.WebAppConfiguration;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.RequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

/**
 * TESTE DE CARACTERIZAÇÃO (Etapa 0) da matriz de autorização REAL: usa o {@link SecurityConfig} de
 * produção + {@code @EnableMethodSecurity} + os controllers reais (com serviços mockados) + {@link
 * GlobalExceptionHandler}. Os filtros de autenticação ({@code SecurityFilter}, {@code
 * RateLimitingFilter}, {@code DeviceTokenAuthFilter}) são substituídos por filtros transparentes —
 * a identidade vem de {@code spring-security-test}. NÃO exercita JWT, rate limit, nem a verificação
 * de Origin do {@code SecurityFilter}.
 *
 * <p>"Negado" = HTTP 401 ou 403. "Permitido" = qualquer outro status (o corpo do controller pode
 * falhar com 4xx/5xx por causa dos mocks; isso não interessa aqui). A matriz abaixo REGISTRA o que
 * o sistema faz hoje; se alguma linha representar uma permissão não desejada pelo negócio (AUD-023
 * / Q-03), a correção é decisão do responsável — este teste só impede mudanças acidentais.
 */
@ExtendWith(SpringExtension.class)
@WebAppConfiguration
@ContextConfiguration(classes = AuthorizationMatrixCharacterizationTest.TestWebConfig.class)
@TestPropertySource(
    properties = {
      "frontend.url=http://localhost:3000",
      "backend.url=http://localhost:8080",
      "r2.environment=test"
    })
class AuthorizationMatrixCharacterizationTest {

  @Configuration
  @EnableWebMvc
  @Import({SecurityConfig.class, GlobalExceptionHandler.class})
  static class TestWebConfig {

    private static <T extends Filter> T passThrough(Class<T> type) {
      return Mockito.mock(
          type,
          invocation -> {
            if (invocation.getMethod().getName().equals("doFilter")
                && invocation.getArguments().length == 3) {
              ((FilterChain) invocation.getArgument(2))
                  .doFilter(invocation.getArgument(0), invocation.getArgument(1));
            }
            return null;
          });
    }

    @Bean
    SecurityFilter securityFilter() {
      return passThrough(SecurityFilter.class);
    }

    @Bean
    RateLimitingFilter rateLimitingFilter() {
      return passThrough(RateLimitingFilter.class);
    }

    @Bean
    DeviceTokenAuthFilter deviceTokenAuthFilter() {
      return passThrough(DeviceTokenAuthFilter.class);
    }

    @Bean
    ClientController clientController() {
      return new ClientController(mock(ClientService.class));
    }

    @Bean
    UserController userController() {
      return new UserController(mock(UserService.class));
    }

    @Bean
    InvoiceController invoiceController() {
      return new InvoiceController(
          mock(InvoiceService.class),
          mock(IssueInvoiceWithBilletService.class),
          mock(InvoiceAnnulmentService.class));
    }

    @Bean
    BilletController billetController() {
      return new BilletController(mock(BilletService.class));
    }

    @Bean
    CombinedScoreController combinedScoreController() {
      return new CombinedScoreController(
          mock(CombinedScoreService.class),
          mock(CombinedScorePhotoService.class),
          mock(CombinedScoreClientChangeService.class),
          mock(CombinedScoreRecalculationService.class));
    }

    @Bean
    com.hortifruti.sl.hortifruti.controller.backup.BackupController backupController() {
      return new com.hortifruti.sl.hortifruti.controller.backup.BackupController(
          mock(com.hortifruti.sl.hortifruti.service.backup.BackupService.class),
          mock(com.hortifruti.sl.hortifruti.service.backup.oauth.GoogleOAuthService.class));
    }

    @Bean
    com.hortifruti.sl.hortifruti.controller.notification.NotificationController
        notificationController() {
      return new com.hortifruti.sl.hortifruti.controller.notification.NotificationController(
          mock(com.hortifruti.sl.hortifruti.service.notification.NotificationService.class),
          mock(
              com.hortifruti.sl.hortifruti.service.notification.NotificationOperationService.class),
          mock(com.hortifruti.sl.hortifruti.service.notification.BulkNotificationService.class),
          mock(
              com.hortifruti.sl.hortifruti.service.notification.DatabaseStorageAlertService.class));
    }

    @Bean
    com.hortifruti.sl.hortifruti.controller.billing.CombinedScoreCancellationController
        combinedScoreCancellationController() {
      return new com.hortifruti.sl.hortifruti.controller.billing
          .CombinedScoreCancellationController(mock(CombinedScoreCancellationService.class));
    }

    @Bean
    com.hortifruti.sl.hortifruti.controller.operation.ExternalOperationController
        externalOperationController() {
      return new com.hortifruti.sl.hortifruti.controller.operation.ExternalOperationController(
          mock(com.hortifruti.sl.hortifruti.service.operation.ExternalOperationAdminService.class));
    }

    @Bean
    NotaController notaController() {
      return new NotaController(
          mock(NotaUploadService.class),
          mock(GeminiExtractionService.class),
          mock(CapturaNotaPendenteService.class),
          mock(NotaPrecoOficialChecker.class));
    }
  }

  @Autowired WebApplicationContext context;

  MockMvc mvc;

  @BeforeEach
  void setUp() {
    mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
  }

  private enum Perfil {
    ANONIMO,
    EMPLOYEE,
    MANAGER,
    DEVICE_CAPTURE
  }

  private int status(Perfil perfil, HttpMethod method, String path) throws Exception {
    var roleUser = user(perfil.name().toLowerCase()).roles(perfil.name());
    RequestBuilder req;
    if (path.equals("/api/compras/notas/capturas")) {
      var multipart =
          MockMvcRequestBuilders.multipart(path)
              .file(new MockMultipartFile("file", "n.jpg", "image/jpeg", new byte[] {1}));
      if (perfil != Perfil.ANONIMO) {
        multipart.with(roleUser);
      }
      req = multipart;
    } else {
      var simple = MockMvcRequestBuilders.request(method, path);
      if (perfil != Perfil.ANONIMO) {
        simple.with(roleUser);
      }
      req = simple;
    }
    return mvc.perform(req).andReturn().getResponse().getStatus();
  }

  private static boolean negado(int status) {
    return status == 401 || status == 403;
  }

  // método, caminho, anônimo, EMPLOYEE, MANAGER, DEVICE_CAPTURE  (true = permitido)
  static Stream<Arguments> matriz() {
    return Stream.of(
        // --- regras explícitas do SecurityConfig ---
        Arguments.of(HttpMethod.GET, "/clients/1", false, true, true, false),
        Arguments.of(HttpMethod.GET, "/users/all", false, false, true, false),
        // --- catch-all (EMPLOYEE ou MANAGER) sem @PreAuthorize: AUD-023 ---
        Arguments.of(HttpMethod.DELETE, "/invoices/ref-1/cancel", false, true, true, false),
        Arguments.of(HttpMethod.POST, "/invoices/issue/1", false, true, true, false),
        Arguments.of(HttpMethod.GET, "/invoices/consulta/ref-1", false, true, true, false),
        Arguments.of(HttpMethod.POST, "/billet/cancel/1", false, true, true, false),
        Arguments.of(HttpMethod.PATCH, "/billet/mark-paid/1", false, true, true, false),
        // AUD-016 (PEND-04): a emissão de boleto é POST (antes era GET), acessível a EMPLOYEE
        Arguments.of(HttpMethod.POST, "/billet/generate/1?number=1", false, true, true, false),
        Arguments.of(HttpMethod.DELETE, "/combined-scores/1", false, true, true, false),
        // --- @PreAuthorize("hasRole('MANAGER')") ---
        Arguments.of(HttpMethod.DELETE, "/clients/1", false, false, true, false),
        Arguments.of(HttpMethod.POST, "/invoices/ref-1/annul", false, false, true, false),
        Arguments.of(
            HttpMethod.GET,
            "/invoices/xml-storage?startDate=2026-01-01&endDate=2026-01-31",
            false,
            false,
            true,
            false),
        // --- Etapa 1: gestão de operações externas, SÓ MANAGER (SecurityConfig + @PreAuthorize)
        // ---
        Arguments.of(HttpMethod.GET, "/external-operations", false, false, true, false),
        Arguments.of(HttpMethod.GET, "/external-operations/summary", false, false, true, false),
        Arguments.of(HttpMethod.GET, "/external-operations/1", false, false, true, false),
        Arguments.of(
            HttpMethod.POST, "/external-operations/1/reconcile", false, false, true, false),
        Arguments.of(
            HttpMethod.POST,
            "/external-operations/1/resolve-not-executed",
            false,
            false,
            true,
            false),
        // --- Etapa 2.1-e: backup e alerta de armazenamento, SÓ MANAGER (@PreAuthorize) ---
        Arguments.of(HttpMethod.POST, "/backup", false, false, true, false),
        Arguments.of(HttpMethod.GET, "/backup/storage", false, false, true, false),
        Arguments.of(
            HttpMethod.POST,
            "/api/notifications/test/database-storage-alert",
            false,
            false,
            true,
            false),
        Arguments.of(
            HttpMethod.GET, "/api/notifications/accounting/recipients", false, false, true, false),
        // --- celular vinculado: SÓ o endpoint de captura ---
        Arguments.of(HttpMethod.POST, "/api/compras/notas/capturas", false, true, true, true),
        Arguments.of(HttpMethod.GET, "/api/compras/notas/pendentes", false, true, true, false));
  }

  @ParameterizedTest(name = "{0} {1} -> anon={2} employee={3} manager={4} device={5}")
  @MethodSource("matriz")
  void matrizDeAutorizacao(
      HttpMethod method,
      String path,
      boolean anonimo,
      boolean employee,
      boolean manager,
      boolean device)
      throws Exception {
    assertThat(!negado(status(Perfil.ANONIMO, method, path)))
        .as("anônimo em %s %s", method, path)
        .isEqualTo(anonimo);
    assertThat(!negado(status(Perfil.EMPLOYEE, method, path)))
        .as("EMPLOYEE em %s %s", method, path)
        .isEqualTo(employee);
    assertThat(!negado(status(Perfil.MANAGER, method, path)))
        .as("MANAGER em %s %s", method, path)
        .isEqualTo(manager);
    assertThat(!negado(status(Perfil.DEVICE_CAPTURE, method, path)))
        .as("DEVICE_CAPTURE em %s %s", method, path)
        .isEqualTo(device);
  }

  @ParameterizedTest(name = "rota pública {1}")
  @MethodSource("rotasPublicas")
  void rotasPublicasNaoSaoBarradasPeloSecurityConfig(HttpMethod method, String path)
      throws Exception {
    // Nesta fatia de contexto não há controller para essas rotas (resposta 404); o que importa é
    // que o SecurityConfig NÃO responde 401/403 para um anônimo.
    assertThat(negado(status(Perfil.ANONIMO, method, path))).as("%s %s", method, path).isFalse();
  }

  static Stream<Arguments> rotasPublicas() {
    return Stream.of(
        Arguments.of(HttpMethod.POST, "/auth"),
        Arguments.of(HttpMethod.POST, "/auth/refresh"),
        Arguments.of(HttpMethod.POST, "/auth/logout"),
        Arguments.of(HttpMethod.GET, "/auth/me"),
        Arguments.of(HttpMethod.GET, "/actuator/health"),
        Arguments.of(HttpMethod.GET, "/backup/oauth2callback"),
        Arguments.of(HttpMethod.POST, "/api/dispositivos/pareamento/confirmar"),
        Arguments.of(HttpMethod.GET, "/api/dispositivos/pareamento/status"),
        Arguments.of(HttpMethod.GET, "/v3/api-docs/x"),
        Arguments.of(HttpMethod.GET, "/ws/realtime"));
  }

  @Test
  void rotaDesconhecidaExigeEmployeeOuManager() throws Exception {
    // catch-all deliberadamente restritivo: nem DEVICE_CAPTURE nem anônimo
    assertThat(negado(status(Perfil.ANONIMO, HttpMethod.GET, "/qualquer/coisa"))).isTrue();
    assertThat(negado(status(Perfil.DEVICE_CAPTURE, HttpMethod.GET, "/qualquer/coisa"))).isTrue();
    assertThat(negado(status(Perfil.EMPLOYEE, HttpMethod.GET, "/qualquer/coisa"))).isFalse();
    assertThat(negado(status(Perfil.MANAGER, HttpMethod.GET, "/qualquer/coisa"))).isFalse();
  }

  @Test
  void anonimoRecebe401_naoRedireciona() throws Exception {
    // Etapa 4: entry point próprio — anônimo é "não autenticado" (401), sem redirecionar. Antes da
    // Etapa 4 o entry point padrão do Spring respondia 403.
    assertThat(status(Perfil.ANONIMO, HttpMethod.GET, "/clients/1")).isEqualTo(401);
  }

  @Test
  void accessDeniedDoPreAuthorizeViraJson403PeloHandlerGlobal() throws Exception {
    var resposta =
        mvc.perform(
                MockMvcRequestBuilders.post("/invoices/ref-1/annul")
                    .with(SecurityMockMvcRequestPostProcessors.user("e").roles("EMPLOYEE")))
            .andReturn()
            .getResponse();

    assertThat(resposta.getStatus()).isEqualTo(403);
    assertThat(resposta.getContentAsString())
        .contains("Acesso Negado")
        .contains("Você não tem permissão para acessar este recurso.");
  }
}
