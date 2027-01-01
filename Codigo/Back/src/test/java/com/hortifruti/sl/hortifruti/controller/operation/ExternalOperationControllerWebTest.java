package com.hortifruti.sl.hortifruti.controller.operation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.hortifruti.sl.hortifruti.config.auth.DeviceTokenAuthFilter;
import com.hortifruti.sl.hortifruti.config.auth.RateLimitingFilter;
import com.hortifruti.sl.hortifruti.config.auth.SecurityConfig;
import com.hortifruti.sl.hortifruti.config.auth.SecurityFilter;
import com.hortifruti.sl.hortifruti.exception.GlobalExceptionHandler;
import com.hortifruti.sl.hortifruti.model.operation.ExternalOperation;
import com.hortifruti.sl.hortifruti.model.operation.ExternalOperationStatus;
import com.hortifruti.sl.hortifruti.model.operation.ExternalOperationType;
import com.hortifruti.sl.hortifruti.repository.operation.ExternalOperationRepository;
import com.hortifruti.sl.hortifruti.service.operation.ExternalOperationAdminService;
import com.hortifruti.sl.hortifruti.service.operation.ExternalOperationReconciler;
import com.hortifruti.sl.hortifruti.service.operation.ExternalOperationService;
import jakarta.servlet.Filter;
import jakarta.servlet.FilterChain;
import java.util.List;
import java.util.Optional;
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
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.http.MediaType;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.springframework.test.context.web.WebAppConfiguration;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

/**
 * API administrativa de operações externas, ponta a ponta na camada web: {@link SecurityConfig}
 * real + {@code @PreAuthorize} + controller real + serviço de gestão REAL (repositório e
 * reconciliadores simulados) + {@link GlobalExceptionHandler}. Cobre permissões por perfil,
 * identidade gravada na auditoria, códigos HTTP e a recuperação (conciliar / encerrar) de operações
 * pendentes. Os filtros de JWT/rate limit são transparentes (identidade vem de
 * spring-security-test) — mesma limitação da matriz de autorização.
 */
@ExtendWith(SpringExtension.class)
@WebAppConfiguration
@ContextConfiguration(classes = ExternalOperationControllerWebTest.Config.class)
@TestPropertySource(
    properties = {
      "frontend.url=http://localhost:3000",
      "backend.url=http://localhost:8080",
      "r2.environment=test"
    })
class ExternalOperationControllerWebTest {

  static final ExternalOperationRepository REPOSITORY = mock(ExternalOperationRepository.class);
  static final ExternalOperationService OPERATIONS = mock(ExternalOperationService.class);
  static final ExternalOperationReconciler RECONCILER = mock(ExternalOperationReconciler.class);

  @Configuration
  @EnableWebMvc
  @org.springframework.data.web.config.EnableSpringDataWebSupport(
      pageSerializationMode =
          org.springframework.data.web.config.EnableSpringDataWebSupport.PageSerializationMode
              .VIA_DTO)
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
    ExternalOperationController externalOperationController() {
      when(RECONCILER.type()).thenReturn(ExternalOperationType.NFE_ISSUE);
      return new ExternalOperationController(
          new ExternalOperationAdminService(REPOSITORY, OPERATIONS, List.of(RECONCILER)));
    }
  }

  @Autowired WebApplicationContext context;
  MockMvc mvc;

  @BeforeEach
  void setUp() {
    reset(REPOSITORY, OPERATIONS, RECONCILER);
    mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
  }

  private ExternalOperation op(long id, ExternalOperationType type) {
    ExternalOperation op = ExternalOperation.start(type, 5L, "ref-" + id);
    ReflectionTestUtils.setField(op, "id", id);
    when(REPOSITORY.findById(id)).thenReturn(Optional.of(op));
    return op;
  }

  private static org.springframework.test.web.servlet.request.RequestPostProcessor gerente() {
    return user("gerente@hortifruti.com").roles("MANAGER");
  }

  // -------------------------------------------------------------------------------- permissões

  @Test
  @DisplayName(
      "EMPLOYEE/dispositivo (403) e anônimo (401) são barrados em TODAS as operações — nada chega ao"
          + " serviço")
  void quemNaoEhGerenteNaoAcessaNada() throws Exception {
    for (var perfil : new String[] {"EMPLOYEE", "DEVICE_CAPTURE", null}) {
      var post = user("x").roles(perfil == null ? "NONE" : perfil);
      for (var req :
          List.of(
              MockMvcRequestBuilders.get("/external-operations"),
              MockMvcRequestBuilders.get("/external-operations/summary"),
              MockMvcRequestBuilders.get("/external-operations/1"),
              MockMvcRequestBuilders.post("/external-operations/1/reconcile"),
              MockMvcRequestBuilders.post("/external-operations/1/resolve-not-executed")
                  .contentType(MediaType.APPLICATION_JSON)
                  .content("{\"note\":\"justificativa suficientemente longa\"}"))) {
        var r = perfil == null ? req : req.with(post);
        // Autenticado sem a role -> 403; anônimo -> 401 (entry point próprio, Etapa 4).
        mvc.perform(r)
            .andExpect(perfil == null ? status().isUnauthorized() : status().isForbidden());
      }
    }
    verifyNoInteractions(REPOSITORY, OPERATIONS, RECONCILER);
  }

  // -------------------------------------------------------------------------------- consulta

  @Test
  @DisplayName("Gerente lista por padrão só as ABERTAS e o tamanho de página é limitado a 100")
  void listaPadraoEhAbertasComTetoDePagina() throws Exception {
    ExternalOperation existente = op(1, ExternalOperationType.NFE_ISSUE);
    when(REPOSITORY.findAll(
            org.mockito.ArgumentMatchers
                .<org.springframework.data.jpa.domain.Specification<ExternalOperation>>any(),
            any(Pageable.class)))
        .thenReturn(
            new PageImpl<>(
                List.of(existente), org.springframework.data.domain.PageRequest.of(0, 20), 1));

    mvc.perform(MockMvcRequestBuilders.get("/external-operations?size=5000").with(gerente()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[0].id").value(1))
        .andExpect(jsonPath("$.content[0].status").value("STARTED"))
        .andExpect(jsonPath("$.content[0].type").value("NFE_ISSUE"))
        .andExpect(jsonPath("$.content[0].open").value(true));

    ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);
    verify(REPOSITORY)
        .findAll(
            org.mockito.ArgumentMatchers
                .<org.springframework.data.jpa.domain.Specification<ExternalOperation>>any(),
            pageable.capture());
    assertThat(pageable.getValue().getPageSize()).isEqualTo(100);
    assertThat(pageable.getValue().getSort().toString()).contains("id: DESC");
  }

  @Test
  @DisplayName("Resumo devolve a contagem de todas as situações")
  void resumo() throws Exception {
    when(REPOSITORY.countByStatus(ExternalOperationStatus.UNKNOWN)).thenReturn(2L);

    mvc.perform(MockMvcRequestBuilders.get("/external-operations/summary").with(gerente()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.UNKNOWN").value(2))
        .andExpect(jsonPath("$.EXTERNAL_CONFIRMED").value(0));
  }

  @Test
  @DisplayName("Operação inexistente => 404")
  void naoEncontrada() throws Exception {
    when(REPOSITORY.findById(99L)).thenReturn(Optional.empty());

    mvc.perform(MockMvcRequestBuilders.get("/external-operations/99").with(gerente()))
        .andExpect(status().isNotFound());
  }

  // -------------------------------------------------------------------------------- auditoria

  @Test
  @DisplayName(
      "AUDITORIA: o encerramento manual grava o usuário AUTENTICADO (não um texto do corpo) e a justificativa")
  void encerramentoManualAuditaOUsuarioAutenticado() throws Exception {
    ExternalOperation o = op(3, ExternalOperationType.NFE_ISSUE);
    o.markUnknown("timeout");

    mvc.perform(
            MockMvcRequestBuilders.post("/external-operations/3/resolve-not-executed")
                .with(gerente())
                .contentType(MediaType.APPLICATION_JSON)
                // tentativa de forjar o autor no corpo: é ignorada
                .content(
                    "{\"note\":\"Confirmei na Focus que a ref não existe\",\"resolvedBy\":\"outra.pessoa\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("FAILED"))
        .andExpect(jsonPath("$.resolvedBy").value("gerente@hortifruti.com"))
        .andExpect(jsonPath("$.open").value(false));

    verify(REPOSITORY).save(o);
    assertThat(o.getResolvedBy()).isEqualTo("gerente@hortifruti.com");
    assertThat(o.getLastError()).contains("gerente@hortifruti.com").contains("Confirmei na Focus");
  }

  @Test
  @DisplayName("Encerramento manual sem justificativa suficiente => 400 e NADA é gravado")
  void justificativaCurta() throws Exception {
    ExternalOperation o = op(3, ExternalOperationType.NFE_ISSUE);
    o.markUnknown("timeout");

    mvc.perform(
            MockMvcRequestBuilders.post("/external-operations/3/resolve-not-executed")
                .with(gerente())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"note\":\"curta\"}"))
        .andExpect(status().isBadRequest());

    assertThat(o.getStatus()).isEqualTo(ExternalOperationStatus.UNKNOWN);
    verify(REPOSITORY, org.mockito.Mockito.never()).save(any());
  }

  @Test
  @DisplayName(
      "Encerrar EXTERNAL_CONFIRMED manualmente => 409 (o externo já executou); estado intacto")
  void naoEncerraConfirmadaNoExterno() throws Exception {
    ExternalOperation o = op(4, ExternalOperationType.NFE_ISSUE);
    o.markExternalConfirmed("db caiu");

    mvc.perform(
            MockMvcRequestBuilders.post("/external-operations/4/resolve-not-executed")
                .with(gerente())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"note\":\"justificativa suficientemente longa\"}"))
        .andExpect(status().isConflict());

    assertThat(o.getStatus()).isEqualTo(ExternalOperationStatus.EXTERNAL_CONFIRMED);
    assertThat(o.getResolvedBy()).isNull();
  }

  // -------------------------------------------------------------------------------- recuperação

  @Test
  @DisplayName(
      "RECUPERAÇÃO: conciliar agora aciona o reconciliador do tipo (só consulta) e devolve o estado")
  void conciliarAgora() throws Exception {
    ExternalOperation o = op(5, ExternalOperationType.NFE_ISSUE);
    org.mockito.Mockito.doAnswer(
            inv -> {
              ((ExternalOperation) inv.getArgument(0)).markSucceeded();
              return null;
            })
        .when(RECONCILER)
        .reconcile(o);

    mvc.perform(MockMvcRequestBuilders.post("/external-operations/5/reconcile").with(gerente()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("SUCCEEDED"));

    verify(RECONCILER).reconcile(o);
  }

  @Test
  @DisplayName("Conciliar operação já encerrada => 409 sem acionar o reconciliador")
  void conciliarEncerrada() throws Exception {
    ExternalOperation o = op(6, ExternalOperationType.NFE_ISSUE);
    o.markFailed("x");

    mvc.perform(MockMvcRequestBuilders.post("/external-operations/6/reconcile").with(gerente()))
        .andExpect(status().isConflict());

    verify(RECONCILER, org.mockito.Mockito.never()).reconcile(any());
  }
}
