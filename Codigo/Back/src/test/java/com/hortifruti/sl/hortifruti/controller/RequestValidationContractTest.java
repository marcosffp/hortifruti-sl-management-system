package com.hortifruti.sl.hortifruti.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.hortifruti.sl.hortifruti.controller.operation.ExternalOperationController;
import com.hortifruti.sl.hortifruti.controller.purchase.TabelaPrecoClienteController;
import com.hortifruti.sl.hortifruti.dto.operation.ExternalOperationResponse;
import com.hortifruti.sl.hortifruti.dto.purchase.tabelapreco.TabelaPrecoClienteResponse;
import com.hortifruti.sl.hortifruti.exception.GlobalExceptionHandler;
import com.hortifruti.sl.hortifruti.exception.operation.ExternalOperationAdminException;
import com.hortifruti.sl.hortifruti.exception.product.FiscalProductNaoEncontradoException;
import com.hortifruti.sl.hortifruti.model.AuthenticatedUser;
import com.hortifruti.sl.hortifruti.service.operation.ExternalOperationAdminService;
import com.hortifruti.sl.hortifruti.service.purchase.tabelapreco.TabelaPrecoClienteDuplicacaoService;
import com.hortifruti.sl.hortifruti.service.purchase.tabelapreco.TabelaPrecoClienteExportService;
import com.hortifruti.sl.hortifruti.service.purchase.tabelapreco.TabelaPrecoClienteImportService;
import com.hortifruti.sl.hortifruti.service.purchase.tabelapreco.TabelaPrecoClientePdfGenerator;
import com.hortifruti.sl.hortifruti.service.purchase.tabelapreco.TabelaPrecoClienteReviewService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/**
 * Contrato de entrada (Etapa 3.8.1) dos três endpoints que não tinham {@code @Valid}. Regra: status
 * HTTP e mensagem que o frontend já recebia ({@code tabelaPrecoClienteService.ts} lê {@code
 * message}) não mudam; a validação estrutural passa a valer já no DTO e o service nem é chamado.
 */
class RequestValidationContractTest {

  ExternalOperationAdminService operations = mock(ExternalOperationAdminService.class);
  TabelaPrecoClienteReviewService review = mock(TabelaPrecoClienteReviewService.class);
  TabelaPrecoClienteDuplicacaoService duplicacao = mock(TabelaPrecoClienteDuplicacaoService.class);

  MockMvc mvc =
      MockMvcBuilders.standaloneSetup(
              new ExternalOperationController(operations),
              new TabelaPrecoClienteController(
                  mock(TabelaPrecoClienteImportService.class),
                  review,
                  mock(TabelaPrecoClienteExportService.class),
                  duplicacao,
                  mock(TabelaPrecoClientePdfGenerator.class)))
          .setControllerAdvice(new GlobalExceptionHandler())
          .build();

  @BeforeEach
  void autentica() {
    AuthenticatedUser usuario = mock(AuthenticatedUser.class);
    when(usuario.getId()).thenReturn(7L);
    SecurityContextHolder.getContext()
        .setAuthentication(
            new UsernamePasswordAuthenticationToken(usuario, null, java.util.List.of()));
  }

  @AfterEach
  void limpa() {
    SecurityContextHolder.clearContext();
  }

  // ----------------------------------------------------------------- resolve-not-executed

  @Test
  @DisplayName("Nota válida chega ao service (autor = usuário autenticado)")
  void notaValida() throws Exception {
    when(operations.resolveAsNotExecuted(anyLong(), any(), any()))
        .thenReturn(mock(ExternalOperationResponse.class));
    org.springframework.security.core.Authentication auth =
        new UsernamePasswordAuthenticationToken("gerente@x.com", null, java.util.List.of());

    mvc.perform(
            post("/external-operations/3/resolve-not-executed")
                .principal(auth)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"note\":\"justificativa suficientemente longa\"}"))
        .andExpect(status().isOk());
    verify(operations)
        .resolveAsNotExecuted(3L, "gerente@x.com", "justificativa suficientemente longa");
  }

  @Test
  @DisplayName("Sem o campo note -> 400 com a MESMA mensagem do service; service não é chamado")
  void notaAusente() throws Exception {
    mvc.perform(
            post("/external-operations/3/resolve-not-executed")
                .principal(new UsernamePasswordAuthenticationToken("g", null, java.util.List.of()))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
        .andExpect(status().isBadRequest())
        .andExpect(
            jsonPath("$.message").value("Informe uma justificativa de pelo menos 10 caracteres."));
    verifyNoInteractions(operations);
  }

  @Test
  @DisplayName("Nota curta continua sendo regra do service: 400 e mesma mensagem")
  void notaCurtaContinuaNoService() throws Exception {
    when(operations.resolveAsNotExecuted(anyLong(), any(), eq("curta")))
        .thenThrow(
            ExternalOperationAdminException.invalidRequest(
                "Informe uma justificativa de pelo menos 10 caracteres."));

    mvc.perform(
            post("/external-operations/3/resolve-not-executed")
                .principal(new UsernamePasswordAuthenticationToken("g", null, java.util.List.of()))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"note\":\"curta\"}"))
        .andExpect(status().isBadRequest())
        .andExpect(
            jsonPath("$.message").value("Informe uma justificativa de pelo menos 10 caracteres."));
  }

  // ----------------------------------------------------------------------- confirmar item

  @Test
  @DisplayName("Código fiscal válido chega ao service")
  void codigoValido() throws Exception {
    when(review.confirmarItem(anyLong(), anyLong(), any(), any()))
        .thenReturn(mock(TabelaPrecoClienteResponse.class));

    mvc.perform(
            post("/api/compras/tabelas-preco-cliente/1/itens/2/confirmar")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"fiscalProductCode\":\"ABC1\"}"))
        .andExpect(status().isOk());
    verify(review).confirmarItem(1L, 2L, "ABC1", 7L);
  }

  @Test
  @DisplayName(
      "Código ausente ou em branco -> 400 (antes: 404 'Produto fiscal null não encontrado')")
  void codigoAusenteOuBranco() throws Exception {
    for (String corpo : new String[] {"{}", "{\"fiscalProductCode\":\"  \"}"}) {
      mvc.perform(
              post("/api/compras/tabelas-preco-cliente/1/itens/2/confirmar")
                  .contentType(MediaType.APPLICATION_JSON)
                  .content(corpo))
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.message").value("Informe o código do produto fiscal."));
    }
    verifyNoInteractions(review);
  }

  @Test
  @DisplayName("Código inexistente continua 404 com a mesma mensagem (regra do service)")
  void codigoInexistente() throws Exception {
    when(review.confirmarItem(anyLong(), anyLong(), eq("ZZZ"), any()))
        .thenThrow(new FiscalProductNaoEncontradoException("Produto fiscal ZZZ não encontrado."));

    mvc.perform(
            post("/api/compras/tabelas-preco-cliente/1/itens/2/confirmar")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"fiscalProductCode\":\"ZZZ\"}"))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.message").value("Produto fiscal ZZZ não encontrado."));
  }

  // --------------------------------------------------------------------------- duplicar

  @Test
  @DisplayName("Competência válida chega ao service")
  void competenciaValida() throws Exception {
    when(duplicacao.duplicar(anyLong(), anyInt(), anyInt(), any()))
        .thenReturn(mock(TabelaPrecoClienteResponse.class));

    mvc.perform(
            post("/api/compras/tabelas-preco-cliente/1/duplicar")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"competenciaMes\":3,\"competenciaAno\":2027}"))
        .andExpect(status().isOk());
    verify(duplicacao).duplicar(1L, 3, 2027, 7L);
  }

  @Test
  @DisplayName("Mês 0, 13 ou ausente, e ano ausente -> 400 'Competência de destino inválida.'")
  void competenciaInvalida() throws Exception {
    for (String corpo :
        new String[] {
          "{\"competenciaMes\":0,\"competenciaAno\":2027}",
          "{\"competenciaMes\":13,\"competenciaAno\":2027}",
          "{\"competenciaAno\":2027}",
          "{\"competenciaMes\":3}",
          "{}"
        }) {
      mvc.perform(
              post("/api/compras/tabelas-preco-cliente/1/duplicar")
                  .contentType(MediaType.APPLICATION_JSON)
                  .content(corpo))
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.message").value("Competência de destino inválida."));
    }
    verify(duplicacao, never()).duplicar(anyLong(), anyInt(), anyInt(), any());
  }
}
