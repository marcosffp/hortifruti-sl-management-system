package com.hortifruti.sl.hortifruti.exception;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.hortifruti.sl.hortifruti.config.RequestIdFilter;
import com.hortifruti.sl.hortifruti.dto.cielo.CieloErro;
import com.hortifruti.sl.hortifruti.exception.cielo.CieloEnvioEmAndamentoException;
import com.hortifruti.sl.hortifruti.exception.cielo.CieloErrosException;
import com.hortifruti.sl.hortifruti.exception.cielo.CieloPrecisaConfirmarException;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Etapa 3.8.5/3.8.6: (a) {@link IllegalArgumentException} NÃO é mais erro de cliente — só {@link
 * InvalidRequestException} é; (b) erros trazem {@code timestamp} e, com {@link RequestIdFilter},
 * {@code requestId}; (c) os três erros da Cielo seguem o formato padrão sem perder os campos
 * funcionais nem o alias legado {@code mensagem}.
 */
class GlobalExceptionHandlerClassificationTest {

  @RestController
  @RequestMapping("/t")
  static class Stub {
    @GetMapping("/iae")
    String iae() {
      throw new IllegalArgumentException("bug interno: coluna users.password_hash nula");
    }

    @GetMapping("/nfe")
    String nfe() {
      Integer.parseInt("12x");
      return "";
    }

    @GetMapping("/invalid")
    String invalid() {
      throw new InvalidRequestException("Canal inválido: \"X\".");
    }

    @GetMapping("/cielo-erros")
    String cieloErros() {
      throw new CieloErrosException(
          List.of(new CieloErro("E1", "Arquivo vazio"), new CieloErro("E2", "Data inválida")));
    }

    @GetMapping("/cielo-confirmar")
    String cieloConfirmar() {
      throw new CieloPrecisaConfirmarException("Isto apaga 3 meses. Confirmar?");
    }

    @GetMapping("/cielo-andamento")
    String cieloAndamento() {
      throw new CieloEnvioEmAndamentoException();
    }
  }

  MockMvc mvc;

  @BeforeEach
  void setUp() {
    mvc =
        MockMvcBuilders.standaloneSetup(new Stub())
            .setControllerAdvice(new GlobalExceptionHandler())
            .addFilters(new RequestIdFilter())
            .build();
  }

  @Test
  @DisplayName(
      "IllegalArgumentException (bug/estado interno) -> 500 genérico, sem vazar a mensagem")
  void iaeNaoEErroDeCliente() throws Exception {
    mvc.perform(get("/t/iae"))
        .andExpect(status().isInternalServerError())
        .andExpect(jsonPath("$.error").value("Erro interno do servidor"))
        .andExpect(content().string(not(containsString("password_hash"))))
        .andExpect(content().string(not(containsString("bug interno"))));
  }

  @Test
  @DisplayName("NumberFormatException (subclasse de IAE) escapando de um service também é 500")
  void numberFormatNaoEErroDeCliente() throws Exception {
    mvc.perform(get("/t/nfe"))
        .andExpect(status().isInternalServerError())
        .andExpect(content().string(not(containsString("12x"))));
  }

  @Test
  @DisplayName("InvalidRequestException -> 400 'Erro de validação' com a mensagem própria")
  void invalidRequest() throws Exception {
    mvc.perform(get("/t/invalid"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error").value("Erro de validação"))
        .andExpect(jsonPath("$.message").value("Canal inválido: \"X\"."));
  }

  @Test
  @DisplayName("Erros trazem timestamp ISO-8601 e o requestId igual ao header X-Request-Id")
  void rastreabilidade() throws Exception {
    var result =
        mvc.perform(get("/t/invalid")).andExpect(jsonPath("$.timestamp").exists()).andReturn();
    String header = result.getResponse().getHeader("X-Request-Id");
    org.assertj.core.api.Assertions.assertThat(header).isNotBlank();
    org.assertj.core.api.Assertions.assertThat(result.getResponse().getContentAsString())
        .contains("\"requestId\":\"" + header + "\"")
        .containsPattern("\"timestamp\":\"\\d{4}-\\d{2}-\\d{2}T[\\d:.]+Z\"");
  }

  @Test
  @DisplayName("Cielo 422: padrão {error,message} + erros[] + alias legado mensagem")
  void cieloErros() throws Exception {
    mvc.perform(get("/t/cielo-erros"))
        .andExpect(status().isUnprocessableEntity())
        .andExpect(jsonPath("$.error").value("Importação Cielo recusada"))
        .andExpect(jsonPath("$.message").value("Não foi possível atualizar. Nada foi alterado."))
        .andExpect(jsonPath("$.mensagem").value("Não foi possível atualizar. Nada foi alterado."))
        .andExpect(jsonPath("$.erros.length()").value(2))
        .andExpect(jsonPath("$.erros[0].codigo").value("E1"))
        .andExpect(jsonPath("$.erros[0].mensagem").value("Arquivo vazio"))
        .andExpect(jsonPath("$.timestamp").exists());
  }

  @Test
  @DisplayName(
      "Cielo 409 precisa confirmar: precisaConfirmar=true (o front decide o fluxo por ele)")
  void cieloPrecisaConfirmar() throws Exception {
    mvc.perform(get("/t/cielo-confirmar"))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.precisaConfirmar").value(true))
        .andExpect(jsonPath("$.message").value("Isto apaga 3 meses. Confirmar?"))
        .andExpect(jsonPath("$.mensagem").value("Isto apaga 3 meses. Confirmar?"));
  }

  @Test
  @DisplayName("Cielo 409 em andamento: precisaConfirmar=false")
  void cieloEmAndamento() throws Exception {
    mvc.perform(get("/t/cielo-andamento"))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.precisaConfirmar").value(false))
        .andExpect(
            jsonPath("$.message")
                .value("Outro envio está em andamento. Tente novamente em instantes."))
        .andExpect(
            jsonPath("$.mensagem")
                .value("Outro envio está em andamento. Tente novamente em instantes."));
  }
}
