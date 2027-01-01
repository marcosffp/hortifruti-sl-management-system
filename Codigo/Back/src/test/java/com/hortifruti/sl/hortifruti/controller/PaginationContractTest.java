package com.hortifruti.sl.hortifruti.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.hortifruti.sl.hortifruti.controller.finance.StatementController;
import com.hortifruti.sl.hortifruti.controller.purchase.ClientController;
import com.hortifruti.sl.hortifruti.dto.finance.StatementResponse;
import com.hortifruti.sl.hortifruti.exception.GlobalExceptionHandler;
import com.hortifruti.sl.hortifruti.service.finance.StatementService;
import com.hortifruti.sl.hortifruti.service.purchase.client.ClientService;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/**
 * Contrato de paginação (Etapa 3, fase 3.6): padrões e tetos de {@code page}/{@code size}. Os
 * consumidores do front usam size 10 e 20; o teto (100) só afeta pedidos abusivos.
 */
class PaginationContractTest {

  StatementService statements = mock(StatementService.class);
  ClientService clients = mock(ClientService.class);
  MockMvc mvc =
      MockMvcBuilders.standaloneSetup(
              new StatementController(
                  statements,
                  mock(
                      com.hortifruti.sl.hortifruti.service.finance.StatementImportOperationService
                          .class)),
              new ClientController(clients))
          .setControllerAdvice(new GlobalExceptionHandler())
          .build();

  private static <T> Page<T> vazia() {
    return new PageImpl<>(List.of(), org.springframework.data.domain.PageRequest.of(0, 20), 0);
  }

  private Pageable capturaPaginaDeExtratos() {
    ArgumentCaptor<Pageable> captor = ArgumentCaptor.forClass(Pageable.class);
    verify(statements).listAll(captor.capture());
    return captor.getValue();
  }

  @Test
  @DisplayName("Sem parâmetros: página 0, tamanho 20 (padrão preservado)")
  void padrao() throws Exception {
    when(statements.listAll(any())).thenReturn(vazia());
    mvc.perform(get("/statements")).andExpect(status().isOk());
    Pageable p = capturaPaginaDeExtratos();
    assertThat(p.getPageNumber()).isZero();
    assertThat(p.getPageSize()).isEqualTo(20);
  }

  @Test
  @DisplayName("size acima do teto é reduzido a 100 (antes: carregava tudo)")
  void tetoDeTamanho() throws Exception {
    when(statements.listAll(any())).thenReturn(vazia());
    mvc.perform(get("/statements").param("size", "100000")).andExpect(status().isOk());
    assertThat(capturaPaginaDeExtratos().getPageSize()).isEqualTo(100);
  }

  @Test
  @DisplayName("page negativo e size 0 continuam 400 com o formato padrão de erro")
  void parametrosInvalidos() throws Exception {
    mvc.perform(get("/statements").param("page", "-1"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error").value("Erro de validação"));
    mvc.perform(get("/statements").param("size", "0")).andExpect(status().isBadRequest());
  }

  @Test
  @DisplayName("Valor não numérico em page -> 400 (antes: 500)")
  void naoNumerico() throws Exception {
    mvc.perform(get("/statements").param("page", "abc"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.message").value("Valor inválido para o parâmetro 'page'."));
  }

  @Test
  @DisplayName("Estrutura de Page serializada preservada (content/page metadata)")
  void estruturaDaPagina() throws Exception {
    when(statements.listAll(any()))
        .thenReturn(
            new PageImpl<StatementResponse>(
                List.of(), org.springframework.data.domain.PageRequest.of(1, 20), 41));
    mvc.perform(get("/statements").param("page", "1"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content").isArray());
  }

  @Test
  @DisplayName("Mesmo teto na listagem de clientes")
  void tetoClientes() throws Exception {
    when(clients.getClientsWithLastPurchase(any())).thenReturn(vazia());
    mvc.perform(get("/clients/with-last-purchase").param("size", "500")).andExpect(status().isOk());
    ArgumentCaptor<Pageable> captor = ArgumentCaptor.forClass(Pageable.class);
    verify(clients).getClientsWithLastPurchase(captor.capture());
    assertThat(captor.getValue().getPageSize()).isEqualTo(100);
  }
}
