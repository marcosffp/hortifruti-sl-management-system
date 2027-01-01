package com.hortifruti.sl.hortifruti.controller.cielo;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.hortifruti.sl.hortifruti.dto.cielo.CieloErro;
import com.hortifruti.sl.hortifruti.dto.cielo.CieloImportacaoResponse;
import com.hortifruti.sl.hortifruti.exception.GlobalExceptionHandler;
import com.hortifruti.sl.hortifruti.exception.cielo.CieloEnvioEmAndamentoException;
import com.hortifruti.sl.hortifruti.exception.cielo.CieloErrosException;
import com.hortifruti.sl.hortifruti.exception.cielo.CieloPrecisaConfirmarException;
import com.hortifruti.sl.hortifruti.service.cielo.CieloConsultaService;
import com.hortifruti.sl.hortifruti.service.cielo.CieloImportacaoService;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/**
 * Contrato de {@code POST /api/recebimentos-cartao/importar} ponta a ponta na camada web
 * (controller real + {@link GlobalExceptionHandler}, service simulado — nenhuma chamada à Cielo).
 * Fixa o que {@code cieloService.ts} usa: 409 + {@code precisaConfirmar} decide o fluxo de
 * confirmação; 422 + {@code erros[].mensagem} lista os bloqueios; {@code mensagem}/{@code message}
 * trazem o texto.
 */
class CieloRecebimentoControllerContractTest {

  CieloImportacaoService importacao = mock(CieloImportacaoService.class);
  MockMvc mvc =
      MockMvcBuilders.standaloneSetup(
              new CieloRecebimentoController(importacao, mock(CieloConsultaService.class)))
          .setControllerAdvice(new GlobalExceptionHandler())
          .build();

  @BeforeEach
  void autentica() {
    SecurityContextHolder.getContext()
        .setAuthentication(new UsernamePasswordAuthenticationToken("gerente", null, List.of()));
  }

  @AfterEach
  void limpa() {
    SecurityContextHolder.clearContext();
  }

  private org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder
      envio() {
    return multipart("/api/recebimentos-cartao/importar")
        .file(new MockMultipartFile("arquivos", "vendas.csv", "text/csv", "a;b".getBytes()))
        .param("confirmarSubstituicao", "false");
  }

  @Test
  @DisplayName("Sucesso: 200 com o resumo, formato inalterado")
  void sucesso() throws Exception {
    when(importacao.importar(any(), anyBoolean(), anyString()))
        .thenReturn(
            new CieloImportacaoResponse(
                "Atualizado",
                1,
                10,
                2,
                LocalDate.of(2026, 1, 1),
                LocalDate.of(2026, 1, 31),
                List.of()));

    mvc.perform(envio())
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.mensagem").value("Atualizado"))
        .andExpect(jsonPath("$.arquivos").value(1))
        .andExpect(jsonPath("$.periodoInicio").value("2026-01-01"));
  }

  @Test
  @DisplayName("422 com erros bloqueantes")
  void erros() throws Exception {
    when(importacao.importar(any(), anyBoolean(), anyString()))
        .thenThrow(new CieloErrosException(List.of(new CieloErro("C1", "Coluna ausente"))));

    mvc.perform(envio())
        .andExpect(status().isUnprocessableEntity())
        .andExpect(jsonPath("$.message").value("Não foi possível atualizar. Nada foi alterado."))
        .andExpect(jsonPath("$.mensagem").value("Não foi possível atualizar. Nada foi alterado."))
        .andExpect(jsonPath("$.erros[0].codigo").value("C1"))
        .andExpect(jsonPath("$.erros[0].mensagem").value("Coluna ausente"));
  }

  @Test
  @DisplayName(
      "409 precisa confirmar -> o front pede confirmação e reenvia com confirmarSubstituicao")
  void precisaConfirmar() throws Exception {
    when(importacao.importar(any(), anyBoolean(), anyString()))
        .thenThrow(new CieloPrecisaConfirmarException("Vai apagar 2 meses."));

    mvc.perform(envio())
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.precisaConfirmar").value(true))
        .andExpect(jsonPath("$.mensagem").value("Vai apagar 2 meses."));
  }

  @Test
  @DisplayName("409 envio em andamento")
  void emAndamento() throws Exception {
    when(importacao.importar(any(), anyBoolean(), anyString()))
        .thenThrow(new CieloEnvioEmAndamentoException());

    mvc.perform(envio())
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.precisaConfirmar").value(false))
        .andExpect(jsonPath("$.message").exists());
  }

  @Test
  @DisplayName("Falha inesperada -> 500 genérico no formato padrão, sem texto interno")
  void inesperado() throws Exception {
    when(importacao.importar(any(), anyBoolean(), anyString()))
        .thenThrow(new IllegalStateException("jdbc:mysql://interno:3306 senha=abc"));

    mvc.perform(envio())
        .andExpect(status().isInternalServerError())
        .andExpect(jsonPath("$.error").value("Erro interno do servidor"))
        .andExpect(
            org.springframework.test.web.servlet.result.MockMvcResultMatchers.content()
                .string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("senha"))));
  }
}
