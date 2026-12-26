package com.hortifruti.sl.hortifruti.controller.purchase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hortifruti.sl.hortifruti.model.purchase.StatusTabelaPreco;
import com.hortifruti.sl.hortifruti.model.purchase.TabelaPrecoCliente;
import com.hortifruti.sl.hortifruti.service.purchase.tabelapreco.TabelaPrecoClienteDuplicacaoService;
import com.hortifruti.sl.hortifruti.service.purchase.tabelapreco.TabelaPrecoClienteExportService;
import com.hortifruti.sl.hortifruti.service.purchase.tabelapreco.TabelaPrecoClienteImportService;
import com.hortifruti.sl.hortifruti.service.purchase.tabelapreco.TabelaPrecoClientePdfGenerator;
import com.hortifruti.sl.hortifruti.service.purchase.tabelapreco.TabelaPrecoClienteReviewService;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Contrato JSON de {@code GET /api/compras/tabelas-preco-cliente/clientes/{id}}. Antes da 2.4 o
 * controller devolvia a ENTIDADE JPA; agora devolve um DTO. O teste serializa a entidade exatamente
 * como o endpoint antigo fazia (controller de referência abaixo, dentro do mesmo MockMvc) e exige
 * que o JSON do endpoint real seja IGUAL, campo a campo.
 */
class TabelaPrecoClienteListagemContractTest {

  /** Reproduz o endpoint ANTIGO: devolve a entidade como está. */
  @RestController
  @RequestMapping("/legado")
  static class EndpointAntigo {
    final List<TabelaPrecoCliente> dados;

    EndpointAntigo(List<TabelaPrecoCliente> dados) {
      this.dados = dados;
    }

    @GetMapping
    List<TabelaPrecoCliente> listar() {
      return dados;
    }
  }

  private static TabelaPrecoCliente tabela(Long id, int versao, boolean confirmada) {
    return TabelaPrecoCliente.builder()
        .id(id)
        .clienteId(7L)
        .competenciaMes(5)
        .competenciaAno(2025)
        .vigenciaInicio(LocalDate.of(2025, 5, 1))
        .vigenciaFim(LocalDate.of(2025, 5, 31))
        .versao(versao)
        .status(confirmada ? StatusTabelaPreco.CONFIRMADA : StatusTabelaPreco.EM_REVISAO)
        .origemArquivoNome(confirmada ? "tabela.csv" : null)
        .importadoEm(LocalDateTime.of(2025, 4, 30, 10, 15, 30))
        .importadoPor(3L)
        .confirmadoEm(confirmada ? LocalDateTime.of(2025, 5, 2, 8, 0) : null)
        .confirmadoPor(confirmada ? 3L : null)
        .build();
  }

  @Test
  @DisplayName(
      "JSON do endpoint real == JSON da entidade devolvida direto (mesmos campos, nulos e formatos)")
  void jsonIdenticoAoDaEntidade() throws Exception {
    List<TabelaPrecoCliente> dados = List.of(tabela(2L, 2, true), tabela(1L, 1, false));

    TabelaPrecoClienteReviewService review = mock(TabelaPrecoClienteReviewService.class);
    when(review.listarPorCliente(7L))
        .thenReturn(
            dados.stream()
                .map(
                    com.hortifruti.sl.hortifruti.dto.purchase.tabelapreco
                            .TabelaPrecoClienteResumoResponse
                        ::from)
                .toList());
    MockMvc mvc =
        MockMvcBuilders.standaloneSetup(
                new TabelaPrecoClienteController(
                    mock(TabelaPrecoClienteImportService.class),
                    review,
                    mock(TabelaPrecoClienteExportService.class),
                    mock(TabelaPrecoClienteDuplicacaoService.class),
                    mock(TabelaPrecoClientePdfGenerator.class)),
                new EndpointAntigo(dados))
            .build();

    String novo =
        mvc.perform(get("/api/compras/tabelas-preco-cliente/clientes/7"))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();
    String antigo =
        mvc.perform(get("/legado"))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();

    ObjectMapper m = new ObjectMapper();
    JsonNode a = m.readTree(antigo);
    JsonNode n = m.readTree(novo);
    assertThat(n).isEqualTo(a);
    assertThat(n.get(0).fieldNames())
        .toIterable()
        .contains("origemArquivoNome", "importadoPor", "confirmadoPor");
  }
}
