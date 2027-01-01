package com.hortifruti.sl.hortifruti.controller.finance;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.hortifruti.sl.hortifruti.dto.finance.TransactionRequest;
import com.hortifruti.sl.hortifruti.dto.finance.TransactionResponse;
import com.hortifruti.sl.hortifruti.exception.GlobalExceptionHandler;
import com.hortifruti.sl.hortifruti.model.finance.Bank;
import com.hortifruti.sl.hortifruti.model.finance.Category;
import com.hortifruti.sl.hortifruti.model.finance.TransactionType;
import com.hortifruti.sl.hortifruti.service.finance.transaction.TransactionProcessingService;
import java.math.BigDecimal;
import java.time.LocalDate;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/** Contrato de entrada/saída de {@code PUT /transactions/{id}} (PEND-02 e PEND-03). */
class TransactionUpdateContractTest {

  private final TransactionProcessingService service = mock(TransactionProcessingService.class);
  private final MockMvc mvc =
      MockMvcBuilders.standaloneSetup(new TransactionController(service, null, null))
          .setControllerAdvice(new GlobalExceptionHandler())
          .build();

  private static final String BASE =
      "\"transactionDate\":\"2026-12-01\",\"history\":\"Pix\",\"amount\":10.50,"
          + "\"category\":\"VENDAS_PIX\",\"transactionType\":\"CREDITO\"";

  private TransactionResponse resposta() {
    return new TransactionResponse(
        1L,
        null,
        "Pix",
        Category.VENDAS_PIX,
        TransactionType.CREDITO,
        LocalDate.of(2026, 12, 1),
        new BigDecimal("10.50"),
        Bank.SICOOB,
        null,
        "",
        "",
        "");
  }

  private org.springframework.test.web.servlet.ResultActions enviar(String json) throws Exception {
    return mvc.perform(
        put("/transactions/1").contentType(MediaType.APPLICATION_JSON).content(json));
  }

  @Test
  @DisplayName("Sem documento e sem metadados bancários: aceito (campos opcionais)")
  void camposOpcionaisAusentes() throws Exception {
    when(service.updateTransaction(eq(1L), any(TransactionRequest.class))).thenReturn(resposta());

    enviar("{" + BASE + "}").andExpect(status().isOk());

    ArgumentCaptor<TransactionRequest> pedido = ArgumentCaptor.forClass(TransactionRequest.class);
    verify(service).updateTransaction(eq(1L), pedido.capture());
    org.assertj.core.api.Assertions.assertThat(pedido.getValue().document()).isNull();
    org.assertj.core.api.Assertions.assertThat(pedido.getValue().codHistory()).isNull();
  }

  @Test
  @DisplayName("Documento vazio, só com espaços e metadados vazios: aceitos")
  void documentoEmBrancoAceito() throws Exception {
    when(service.updateTransaction(eq(1L), any(TransactionRequest.class))).thenReturn(resposta());

    enviar(
            "{"
                + BASE
                + ",\"document\":\"\",\"codHistory\":\"\",\"batch\":\"\",\"sourceAgency\":\"\"}")
        .andExpect(status().isOk());
    enviar("{" + BASE + ",\"document\":\"   \"}").andExpect(status().isOk());
  }

  @Test
  @DisplayName("A resposta serializa os três campos bancários (vazios continuam vazios)")
  void respostaSerializaCamposBancarios() throws Exception {
    when(service.updateTransaction(eq(1L), any(TransactionRequest.class))).thenReturn(resposta());

    enviar("{" + BASE + "}")
        .andExpect(jsonPath("$.codHistory").value(""))
        .andExpect(jsonPath("$.sourceAgency").value(""))
        .andExpect(jsonPath("$.batch").value(""))
        .andExpect(jsonPath("$.bank").value("SICOOB"));
  }

  @Test
  @DisplayName("Campo desconhecido (ex.: `bank`, que o frontend enviava) é ignorado")
  void bancoNoPedidoEIgnorado() throws Exception {
    when(service.updateTransaction(eq(1L), any(TransactionRequest.class))).thenReturn(resposta());

    enviar("{" + BASE + ",\"bank\":\"SICOOB\"}").andExpect(status().isOk());
  }

  @Test
  @DisplayName("Campos realmente obrigatórios continuam validados (400 com mensagem)")
  void obrigatoriosContinuamValidados() throws Exception {
    enviar(
            "{\"transactionDate\":\"2026-12-01\",\"amount\":10,\"category\":\"VENDAS_PIX\","
                + "\"transactionType\":\"CREDITO\"}")
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.message").exists());
    enviar("{" + BASE.replace("\"history\":\"Pix\"", "\"history\":\"  \"") + "}")
        .andExpect(status().isBadRequest());

    verify(service, never()).updateTransaction(any(), any());
  }

  @Test
  @DisplayName("Texto acima de 255 caracteres nos campos opcionais é recusado (400)")
  void tamanhoMaximo() throws Exception {
    String longo = "x".repeat(256);
    enviar("{" + BASE + ",\"document\":\"" + longo + "\"}").andExpect(status().isBadRequest());
    enviar("{" + BASE + ",\"batch\":\"" + longo + "\"}").andExpect(status().isBadRequest());

    verify(service, never()).updateTransaction(any(), any());
  }
}
