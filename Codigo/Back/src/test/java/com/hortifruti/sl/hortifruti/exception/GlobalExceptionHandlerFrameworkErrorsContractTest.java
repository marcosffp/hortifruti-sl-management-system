package com.hortifruti.sl.hortifruti.exception;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.core.PropertyReferenceException;
import org.springframework.data.core.TypeInformation;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.resource.NoResourceFoundException;

/**
 * Contrato de erro para falhas de <b>protocolo/entrada HTTP</b> geradas pelo próprio Spring (JSON
 * malformado, parâmetro ausente ou de tipo errado, método não suportado, ordenação por propriedade
 * inexistente, upload acima do limite). Antes da Etapa 3 todas caíam no catch-all e viravam {@code
 * 500 Erro interno do servidor}, embora sejam erro do cliente. O formato do corpo é o mesmo de
 * todas as demais respostas de erro ({@code error} + {@code message}) e nunca repete texto interno
 * (Jackson, classe, stack).
 */
class GlobalExceptionHandlerFrameworkErrorsContractTest {

  record Corpo(@NotBlank(message = "O nome é obrigatório.") String nome) {}

  @RestController
  @RequestMapping("/t")
  static class StubController {
    @PostMapping("/corpo")
    String corpo(@Valid @RequestBody Corpo corpo) {
      return corpo.nome();
    }

    @GetMapping("/param")
    String param(@RequestParam int n) {
      return "ok" + n;
    }

    @GetMapping("/id/{id}")
    String id(@PathVariable Long id) {
      return "ok" + id;
    }

    @GetMapping("/ordenacao")
    String ordenacao() {
      throw new PropertyReferenceException(
          "campoInexistente", TypeInformation.of(String.class), List.of());
    }

    @GetMapping("/tamanho")
    String tamanho() {
      throw new MaxUploadSizeExceededException(50L * 1024 * 1024);
    }

    @GetMapping("/recurso")
    String recurso() throws Exception {
      throw new NoResourceFoundException(HttpMethod.GET, "/x/y", "x/y");
    }

    @PostMapping(value = "/parte", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    String parte(@RequestPart("file") MultipartFile file) {
      return "ok";
    }
  }

  private MockMvc mvc;

  @BeforeEach
  void setUp() {
    mvc =
        MockMvcBuilders.standaloneSetup(new StubController())
            .setControllerAdvice(new GlobalExceptionHandler())
            .build();
  }

  @Test
  @DisplayName("JSON malformado -> 400 com mensagem fixa, sem vazar o texto do Jackson")
  void jsonMalformado() throws Exception {
    mvc.perform(
            post("/t/corpo").contentType(MediaType.APPLICATION_JSON).content("{\"nome\": \"a\""))
        .andExpect(status().isBadRequest())
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
        .andExpect(jsonPath("$.error").value("Erro de validação"))
        .andExpect(jsonPath("$.message").value("Corpo da requisição ausente ou malformado."))
        .andExpect(content().string(not(containsString("Jackson"))))
        .andExpect(content().string(not(containsString("com.hortifruti"))));
  }

  @Test
  @DisplayName("Corpo ausente -> 400")
  void corpoAusente() throws Exception {
    mvc.perform(post("/t/corpo").contentType(MediaType.APPLICATION_JSON))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error").value("Erro de validação"));
  }

  @Test
  @DisplayName("Bean Validation no corpo continua 400 com a mensagem do DTO (inalterado)")
  void beanValidationInalterado() throws Exception {
    mvc.perform(
            post("/t/corpo").contentType(MediaType.APPLICATION_JSON).content("{\"nome\":\" \"}"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error").value("Erro de validação"))
        .andExpect(jsonPath("$.message").value("O nome é obrigatório."));
  }

  @Test
  @DisplayName("Parâmetro obrigatório ausente -> 400 nomeando o parâmetro")
  void parametroAusente() throws Exception {
    mvc.perform(get("/t/param"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error").value("Erro de validação"))
        .andExpect(jsonPath("$.message").value("Parâmetro obrigatório ausente: n."));
  }

  @Test
  @DisplayName("Parâmetro de tipo errado -> 400 nomeando o parâmetro, sem repetir o valor")
  void parametroTipoErrado() throws Exception {
    mvc.perform(get("/t/param").param("n", "abc"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.message").value("Valor inválido para o parâmetro 'n'."))
        .andExpect(content().string(not(containsString("abc"))));
  }

  @Test
  @DisplayName("Path variable de tipo errado -> 400")
  void pathVariableTipoErrado() throws Exception {
    mvc.perform(get("/t/id/xyz"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.message").value("Valor inválido para o parâmetro 'id'."));
  }

  @Test
  @DisplayName("Método não suportado -> 405 com Allow")
  void metodoNaoSuportado() throws Exception {
    mvc.perform(patch("/t/param"))
        .andExpect(status().isMethodNotAllowed())
        .andExpect(header().string("Allow", containsString("GET")))
        .andExpect(jsonPath("$.error").value("Método não permitido"));
  }

  @Test
  @DisplayName("Parte multipart ausente -> 400")
  void parteAusente() throws Exception {
    mvc.perform(
            org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart(
                "/t/parte"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error").value("Erro de validação"));
  }

  @Test
  @DisplayName("Ordenação por propriedade inexistente -> 400, sem expor o tipo interno")
  void ordenacaoInvalida() throws Exception {
    mvc.perform(get("/t/ordenacao"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error").value("Erro de validação"))
        .andExpect(jsonPath("$.message").value("Propriedade de ordenação ou filtro inválida."));
  }

  @Test
  @DisplayName("Upload acima do limite -> 413")
  void uploadGrande() throws Exception {
    mvc.perform(get("/t/tamanho"))
        .andExpect(status().isContentTooLarge())
        .andExpect(jsonPath("$.error").value("Arquivo muito grande"));
  }

  @Test
  @DisplayName("Recurso inexistente -> 404 (e não 500)")
  void recursoInexistente() throws Exception {
    mvc.perform(get("/t/recurso"))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.error").value("Recurso não encontrado"));
  }
}
