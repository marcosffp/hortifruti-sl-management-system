package com.hortifruti.sl.hortifruti.controller.billet;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.hortifruti.sl.hortifruti.exception.GlobalExceptionHandler;
import com.hortifruti.sl.hortifruti.exception.purchase.BilletMayExistException;
import com.hortifruti.sl.hortifruti.exception.purchase.CombinedScoreException;
import com.hortifruti.sl.hortifruti.service.billet.BilletPdf;
import com.hortifruti.sl.hortifruti.service.billet.BilletService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/**
 * PEND-04: a emissão de boleto tem efeito colateral real (registra a operação, chama o Sicoob e
 * persiste o boleto), então só pode ser servida por {@code POST}. Nenhuma chamada ao provedor: o
 * {@link BilletService} é um mock.
 */
class BilletControllerGenerateMethodTest {

  private final BilletService service = mock(BilletService.class);
  private final MockMvc mvc =
      MockMvcBuilders.standaloneSetup(new BilletController(service))
          .setControllerAdvice(new GlobalExceptionHandler())
          .build();

  @Test
  @DisplayName("POST emite o boleto e devolve o PDF")
  void postEmite() throws Exception {
    when(service.generateBillet(1L, "SN-1", null))
        .thenReturn(new BilletPdf(new byte[] {1, 2, 3}, "BOL-SN-1.pdf"));

    mvc.perform(post("/billet/generate/1").param("number", "SN-1"))
        .andExpect(status().isOk())
        .andExpect(content().contentType(MediaType.APPLICATION_PDF))
        .andExpect(content().bytes(new byte[] {1, 2, 3}));

    verify(service).generateBillet(1L, "SN-1", null);
  }

  @Test
  @DisplayName("POST repassa a data de vencimento opcional")
  void postComVencimento() throws Exception {
    when(service.generateBillet(1L, "SN-1", "2026-12-31"))
        .thenReturn(new BilletPdf(new byte[] {9}, "BOL-SN-1.pdf"));

    mvc.perform(post("/billet/generate/1").param("number", "SN-1").param("dueDate", "2026-12-31"))
        .andExpect(status().isOk());

    verify(service).generateBillet(1L, "SN-1", "2026-12-31");
  }

  @Test
  @DisplayName("GET NÃO emite boleto: 405 com Allow: POST e o service nunca é chamado")
  void getNaoEmite() throws Exception {
    mvc.perform(get("/billet/generate/1").param("number", "SN-1"))
        .andExpect(status().isMethodNotAllowed())
        .andExpect(header().string("Allow", "POST"))
        .andExpect(jsonPath("$.error").value("Método não permitido"));

    verifyNoInteractions(service);
  }

  @Test
  @DisplayName("PUT, PATCH e DELETE também não emitem")
  void outrosMetodosNaoEmitem() throws Exception {
    mvc.perform(put("/billet/generate/1").param("number", "SN-1"))
        .andExpect(status().isMethodNotAllowed());
    mvc.perform(patch("/billet/generate/1").param("number", "SN-1"))
        .andExpect(status().isMethodNotAllowed());
    mvc.perform(delete("/billet/generate/1").param("number", "SN-1"))
        .andExpect(status().isMethodNotAllowed());

    verify(service, never()).generateBillet(anyLong(), anyString(), any());
  }

  @Test
  @DisplayName("Sem o número do boleto: 400 e nada é emitido")
  void semNumero() throws Exception {
    mvc.perform(post("/billet/generate/1")).andExpect(status().isBadRequest());

    verifyNoInteractions(service);
  }

  @Test
  @DisplayName("Repetir o POST chama o service de novo; a recusa da duplicata é do service")
  void repeticaoDelegaAoService() throws Exception {
    when(service.generateBillet(1L, "SN-1", null))
        .thenReturn(new BilletPdf(new byte[] {1}, "BOL-SN-1.pdf"))
        .thenThrow(
            new CombinedScoreException("Boleto já foi gerado para este agrupamento (id 1)."));

    mvc.perform(post("/billet/generate/1").param("number", "SN-1")).andExpect(status().isOk());
    mvc.perform(post("/billet/generate/1").param("number", "SN-1"))
        .andExpect(status().is4xxClientError())
        .andExpect(
            jsonPath("$.message").value("Boleto já foi gerado para este agrupamento (id 1)."));

    verify(service, times(2)).generateBillet(1L, "SN-1", null);
  }

  @Test
  @DisplayName("Desfecho incerto no provedor chega ao cliente como erro (sem PDF)")
  void erroDeProvedor() throws Exception {
    when(service.generateBillet(1L, "SN-1", null))
        .thenThrow(new BilletMayExistException("O resultado no Sicoob é incerto", null));

    mvc.perform(post("/billet/generate/1").param("number", "SN-1"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.message").value("O resultado no Sicoob é incerto"));
  }
}
