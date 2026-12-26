package com.hortifruti.sl.hortifruti.controller.operation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.hortifruti.sl.hortifruti.TestUsers;
import com.hortifruti.sl.hortifruti.config.auth.DeviceTokenAuthFilter;
import com.hortifruti.sl.hortifruti.config.auth.RateLimitingFilter;
import com.hortifruti.sl.hortifruti.config.auth.SecurityConfig;
import com.hortifruti.sl.hortifruti.config.auth.SecurityFilter;
import com.hortifruti.sl.hortifruti.controller.notification.NotificationController;
import com.hortifruti.sl.hortifruti.dto.notification.NotificationResponse;
import com.hortifruti.sl.hortifruti.dto.operation.OperationStatusResponse;
import com.hortifruti.sl.hortifruti.exception.GlobalExceptionHandler;
import com.hortifruti.sl.hortifruti.exception.operation.OperationException;
import com.hortifruti.sl.hortifruti.model.AuthenticatedUser;
import com.hortifruti.sl.hortifruti.model.operation.IdempotentOperationType;
import com.hortifruti.sl.hortifruti.model.operation.OperationCounts;
import com.hortifruti.sl.hortifruti.model.operation.OperationState;
import com.hortifruti.sl.hortifruti.service.notification.BulkNotificationService;
import com.hortifruti.sl.hortifruti.service.notification.DatabaseStorageAlertService;
import com.hortifruti.sl.hortifruti.service.notification.NotificationOperationService;
import com.hortifruti.sl.hortifruti.service.notification.NotificationService;
import com.hortifruti.sl.hortifruti.service.operation.IdempotentOperationService;
import com.hortifruti.sl.hortifruti.util.BrazilTime;
import jakarta.servlet.Filter;
import jakarta.servlet.FilterChain;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.springframework.test.context.web.WebAppConfiguration;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

/**
 * Camada web das operações idempotentes com {@link SecurityConfig} REAL: autenticação, papéis,
 * mapeamento de erro (com {@code code}), validação do corpo e repasse do {@code Idempotency-Key} (e
 * do usuário autenticado) ao service. Os services são simulados.
 */
@ExtendWith(SpringExtension.class)
@WebAppConfiguration
@ContextConfiguration(classes = OperationControllerWebTest.Config.class)
@TestPropertySource(
    properties = {
      "frontend.url=http://localhost:3000",
      "backend.url=http://localhost:8080",
      "r2.environment=test"
    })
class OperationControllerWebTest {

  static final String KEY = "0123456789abcdef0123456789abcdef";

  static final IdempotentOperationService OPERATIONS = mock(IdempotentOperationService.class);
  static final NotificationOperationService NOTIFICATIONS =
      mock(NotificationOperationService.class);

  @Configuration
  @EnableWebMvc
  @Import({SecurityConfig.class, GlobalExceptionHandler.class})
  static class Config {
    private static <T extends Filter> T passThrough(Class<T> type) {
      return Mockito.mock(
          type,
          inv -> {
            if (inv.getMethod().getName().equals("doFilter") && inv.getArguments().length == 3) {
              ((FilterChain) inv.getArgument(2)).doFilter(inv.getArgument(0), inv.getArgument(1));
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
    OperationController operationController() {
      return new OperationController(OPERATIONS);
    }

    @Bean
    NotificationController notificationController() {
      return new NotificationController(
          mock(NotificationService.class),
          NOTIFICATIONS,
          mock(BulkNotificationService.class),
          mock(DatabaseStorageAlertService.class));
    }
  }

  @Autowired WebApplicationContext context;
  MockMvc mvc;

  @BeforeEach
  void setUp() {
    reset(OPERATIONS, NOTIFICATIONS);
    mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
  }

  private static RequestPostProcessor as(AuthenticatedUser principal, String role) {
    return authentication(
        new UsernamePasswordAuthenticationToken(
            principal, null, List.of(new SimpleGrantedAuthority("ROLE_" + role))));
  }

  private static OperationStatusResponse statusBody(OperationState state) {
    return new OperationStatusResponse(
        KEY,
        IdempotentOperationType.NOTIFICATION_CLIENT,
        state,
        false,
        new OperationCounts(0, 0, 1, 0, 1, 0),
        List.of(),
        BrazilTime.now(),
        BrazilTime.now());
  }

  // ---- autenticação e papéis ----------------------------------------------------------------

  @Test
  @DisplayName("anônimo recebe 401 em consulta, cancelamento e registro; nada chega ao service")
  void anonimoNaoAcessa() throws Exception {
    mvc.perform(MockMvcRequestBuilders.get("/api/operations/" + KEY))
        .andExpect(status().isUnauthorized());
    mvc.perform(MockMvcRequestBuilders.post("/api/operations/" + KEY + "/cancel"))
        .andExpect(status().isUnauthorized());
    mvc.perform(
            MockMvcRequestBuilders.post("/api/operations")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
        .andExpect(status().isUnauthorized());

    verifyNoInteractions(OPERATIONS);
  }

  @Test
  @DisplayName("dispositivo de captura (DEVICE_CAPTURE) é barrado (403)")
  void dispositivoNaoAcessa() throws Exception {
    mvc.perform(
            MockMvcRequestBuilders.get("/api/operations/" + KEY)
                .with(as(TestUsers.employee(), "DEVICE_CAPTURE")))
        .andExpect(status().isForbidden());

    verifyNoInteractions(OPERATIONS);
  }

  @Test
  @DisplayName("funcionário consulta: o service recebe o USUÁRIO autenticado (escopo de acesso)")
  void funcionarioConsultaComEscopo() throws Exception {
    when(OPERATIONS.status(eq(KEY), any())).thenReturn(statusBody(OperationState.PARTIAL));

    mvc.perform(
            MockMvcRequestBuilders.get("/api/operations/" + KEY)
                .with(as(TestUsers.employee(), "EMPLOYEE")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.operationId").value(KEY))
        .andExpect(jsonPath("$.state").value("PARTIAL"))
        .andExpect(jsonPath("$.counts.succeeded").value(1))
        .andExpect(jsonPath("$.counts.unknown").value(1));

    ArgumentCaptor<AuthenticatedUser> user = ArgumentCaptor.forClass(AuthenticatedUser.class);
    verify(OPERATIONS).status(eq(KEY), user.capture());
    assertThat(user.getValue().getUsername()).isEqualTo("funcionario");
  }

  // ---- erros -------------------------------------------------------------------------------

  @Test
  @DisplayName("operação inexistente/alheia: 404 com code OPERATION_NOT_FOUND")
  void naoEncontrada() throws Exception {
    when(OPERATIONS.status(any(), any())).thenThrow(OperationException.notFound());

    mvc.perform(
            MockMvcRequestBuilders.get("/api/operations/" + KEY)
                .with(as(TestUsers.otherEmployee(), "EMPLOYEE")))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("OPERATION_NOT_FOUND"))
        .andExpect(jsonPath("$.message").value("Operação não encontrada."));
  }

  @Test
  @DisplayName("cancelar operação já concluída: 409 com code e estado")
  void cancelarConcluidaE409() throws Exception {
    when(OPERATIONS.cancel(any(), any())).thenThrow(OperationException.notCancellable("SUCCEEDED"));

    mvc.perform(
            MockMvcRequestBuilders.post("/api/operations/" + KEY + "/cancel")
                .with(as(TestUsers.employee(), "EMPLOYEE")))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("OPERATION_NOT_CANCELLABLE"))
        .andExpect(jsonPath("$.operationState").value("SUCCEEDED"));
  }

  @Test
  @DisplayName("cancelar operação válida: 200 com o estado real devolvido pelo backend")
  void cancelar() throws Exception {
    when(OPERATIONS.cancel(any(), any())).thenReturn(statusBody(OperationState.CANCELLED));

    mvc.perform(
            MockMvcRequestBuilders.post("/api/operations/" + KEY + "/cancel")
                .with(as(TestUsers.employee(), "EMPLOYEE")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.state").value("CANCELLED"));
  }

  @Test
  @DisplayName("registro com corpo inválido: 400 e nada chega ao service")
  void registroInvalido() throws Exception {
    for (String body :
        new String[] {
          "{}",
          "{\"operationId\":\"curta\",\"type\":\"NOTIFICATION_CLIENT\",\"recipients\":[\"client:1\"]}",
          "{\"operationId\":\"" + KEY + "\",\"type\":\"NOTIFICATION_CLIENT\",\"recipients\":[]}",
          "{\"operationId\":\"" + KEY + "\",\"type\":\"INEXISTENTE\",\"recipients\":[\"a\"]}"
        }) {
      mvc.perform(
              MockMvcRequestBuilders.post("/api/operations")
                  .with(as(TestUsers.employee(), "EMPLOYEE"))
                  .contentType(MediaType.APPLICATION_JSON)
                  .content(body))
          .andExpect(status().isBadRequest());
    }
    verifyNoInteractions(OPERATIONS);
  }

  @Test
  @DisplayName("registro válido: repassa chave, tipo, destinatários e usuário")
  void registroValido() throws Exception {
    when(OPERATIONS.register(any(), any(), any(), any()))
        .thenReturn(statusBody(OperationState.PENDING));

    mvc.perform(
            MockMvcRequestBuilders.post("/api/operations")
                .with(as(TestUsers.employee(), "EMPLOYEE"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    "{\"operationId\":\""
                        + KEY
                        + "\",\"type\":\"NOTIFICATION_CLIENT\",\"recipients\":[\"client:1\",\"client:2\"]}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.state").value("PENDING"));

    verify(OPERATIONS)
        .register(
            eq(KEY),
            eq(IdempotentOperationType.NOTIFICATION_CLIENT),
            any(),
            eq(List.of("client:1", "client:2")));
  }

  // ---- envio de notificações: cabeçalho Idempotency-Key -------------------------------------

  private org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder
      clientSend() {
    return MockMvcRequestBuilders.multipart("/api/notifications/client/documents")
        .file(new MockMultipartFile("files", "a.pdf", "application/pdf", new byte[] {1}))
        .param("clientId", "7")
        .param("channel", "EMAIL");
  }

  @Test
  @DisplayName("envio a cliente: o Idempotency-Key e o usuário autenticado chegam ao service")
  void envioRepassaChaveEUsuario() throws Exception {
    when(NOTIFICATIONS.sendToClient(any(), any(), any(), any()))
        .thenReturn(new NotificationResponse(true, "ok").withOperation(KEY, "SUCCEEDED"));

    mvc.perform(
            clientSend().header("Idempotency-Key", KEY).with(as(TestUsers.employee(), "EMPLOYEE")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.operationId").value(KEY))
        .andExpect(jsonPath("$.operationState").value("SUCCEEDED"));

    ArgumentCaptor<AuthenticatedUser> user = ArgumentCaptor.forClass(AuthenticatedUser.class);
    verify(NOTIFICATIONS).sendToClient(any(), any(), eq(KEY), user.capture());
    assertThat(user.getValue().getId()).isEqualTo(TestUsers.employee().getId());
  }

  @Test
  @DisplayName("envio sem Idempotency-Key continua aceito (compatibilidade): a chave chega nula")
  void envioSemChave() throws Exception {
    when(NOTIFICATIONS.sendToClient(any(), any(), any(), any()))
        .thenReturn(new NotificationResponse(true, "ok"));

    mvc.perform(clientSend().with(as(TestUsers.employee(), "EMPLOYEE")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.operationId").doesNotExist());

    verify(NOTIFICATIONS).sendToClient(any(), any(), eq(null), any());
  }

  @Test
  @DisplayName("mesma chave com conteúdo diferente: 422 com code IDEMPOTENCY_KEY_REUSED")
  void chaveReutilizadaE422() throws Exception {
    when(NOTIFICATIONS.sendToClient(any(), any(), any(), any()))
        .thenThrow(OperationException.payloadMismatch());

    mvc.perform(
            clientSend().header("Idempotency-Key", KEY).with(as(TestUsers.employee(), "EMPLOYEE")))
        .andExpect(status().isUnprocessableEntity())
        .andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_REUSED"));
  }

  @Test
  @DisplayName("resultado desconhecido volta como 200 com operationState UNKNOWN (não é erro HTTP)")
  void desconhecidoE200() throws Exception {
    when(NOTIFICATIONS.sendToClient(any(), any(), any(), any()))
        .thenReturn(
            new NotificationResponse(false, "Não foi possível confirmar", "UNKNOWN", "UNKNOWN")
                .withOperation(KEY, "UNKNOWN"));

    mvc.perform(
            clientSend().header("Idempotency-Key", KEY).with(as(TestUsers.employee(), "EMPLOYEE")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.success").value(false))
        .andExpect(jsonPath("$.operationState").value("UNKNOWN"));
  }
}
