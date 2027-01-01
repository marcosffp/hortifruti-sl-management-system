package com.hortifruti.sl.hortifruti.exception;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Contrato de {@code BackupException} (tipo, status, título, construtores) e a resposta HTTP do
 * {@code GlobalExceptionHandler} para ela. Escrito ANTES da Etapa 2.1-e; deve continuar verde sem
 * mudar as asserções depois de a classe mudar de pacote (só o import muda).
 */
class BackupExceptionContractTest {

  @RestController
  static class Lanca {
    @GetMapping("/x")
    String x() {
      throw new BackupException("AUTHORIZATION_REQUIRED:https://auth/url");
    }

    @GetMapping("/y")
    String y() {
      throw new BackupException(
          "Erro ao gerar o arquivo CSV de compras.", new RuntimeException("c"));
    }
  }

  MockMvc mvc =
      MockMvcBuilders.standaloneSetup(new Lanca())
          .setControllerAdvice(new GlobalExceptionHandler())
          .build();

  @Test
  void ehExcecaoDeDominioComStatus500TituloEStackTrace() {
    BackupException e = new BackupException("m");
    assertThat(e).isInstanceOf(DomainException.class).isInstanceOf(RuntimeException.class);
    assertThat(e.getHttpStatus()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
    assertThat(e.getErrorTitle()).isEqualTo("Erro de Backup");
    assertThat(e.logStackTrace()).isTrue();
    assertThat(e.getMessage()).isEqualTo("m");
  }

  @Test
  void construtorComCausaPreservaACausa() {
    RuntimeException causa = new RuntimeException("c");
    assertThat(new BackupException("m", causa)).hasMessage("m").hasCause(causa);
  }

  @Test
  void handlerDevolve500ComTituloEMensagem_inclusiveParaOSentinelaDeAutorizacao() throws Exception {
    mvc.perform(get("/x"))
        .andExpect(status().isInternalServerError())
        .andExpect(jsonPath("$.error").value("Erro de Backup"))
        .andExpect(jsonPath("$.message").value("AUTHORIZATION_REQUIRED:https://auth/url"));
    mvc.perform(get("/y"))
        .andExpect(status().isInternalServerError())
        .andExpect(jsonPath("$.error").value("Erro de Backup"))
        .andExpect(jsonPath("$.message").value("Erro ao gerar o arquivo CSV de compras."));
  }
}
