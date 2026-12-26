package com.hortifruti.sl.hortifruti.service.purchase.nota;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hortifruti.sl.hortifruti.integration.gemini.GeminiApiClient;
import com.hortifruti.sl.hortifruti.service.purchase.client.ClienteMatchingService;
import com.hortifruti.sl.hortifruti.service.purchase.tabelapreco.NotaPrecoOficialChecker;
import java.math.BigDecimal;
import java.util.Optional;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.client.RestTemplate;

/** Monta o {@link GeminiExtractionService} para testes, com colaboradores de matching neutros. */
final class GeminiTestSupport {

  private GeminiTestSupport() {}

  static GeminiExtractionService newService(
      RestTemplate restTemplate, ObjectMapper mapper, String apiKey, String model) {
    return newService(restTemplate, mapper, apiKey, model, 1);
  }

  static GeminiExtractionService newService(
      RestTemplate restTemplate,
      ObjectMapper mapper,
      String apiKey,
      String model,
      int tentativasQualidade) {
    ProdutoMatchingService produto = mock(ProdutoMatchingService.class);
    when(produto.buscarMelhorCandidato(any(), any(), any(), any()))
        .thenReturn(new ProdutoMatchingService.Resultado(null, "baixa"));
    ClienteMatchingService cliente = mock(ClienteMatchingService.class);
    when(cliente.buscarMelhorCandidato(any()))
        .thenReturn(new ClienteMatchingService.Resultado(null, null));
    ConversaoCaixaService conversao = mock(ConversaoCaixaService.class);
    when(conversao.converterSeNecessario(any(), any())).thenReturn(Optional.empty());

    GeminiExtractionService service =
        GEMINI_FACTORY.create(
            mock(NotaUploadService.class),
            produto,
            cliente,
            conversao,
            mock(NotaPrecoOficialChecker.class),
            mapper,
            restTemplate,
            apiKey,
            model);
    ReflectionTestUtils.setField(service, "margemConsistencia", new BigDecimal("0.05"));
    ReflectionTestUtils.setField(service, "temperature", 0d);
    ReflectionTestUtils.setField(service, "maxTentativasQualidade", tentativasQualidade);
    ReflectionTestUtils.setField(service, "maxTentativas", 3);
    ReflectionTestUtils.setField(service, "esperaInicialMs", 1L);
    return service;
  }

  interface Factory {
    GeminiExtractionService create(
        NotaUploadService upload,
        ProdutoMatchingService produto,
        ClienteMatchingService cliente,
        ConversaoCaixaService conversao,
        NotaPrecoOficialChecker preco,
        ObjectMapper mapper,
        RestTemplate restTemplate,
        String apiKey,
        String model);
  }

  /** Único ponto que conhece o construtor/configuração do service (muda com a extração). */
  static final Factory GEMINI_FACTORY =
      (upload, produto, cliente, conversao, preco, mapper, restTemplate, apiKey, model) -> {
        GeminiApiClient client = new GeminiApiClient(restTemplate);
        ReflectionTestUtils.setField(client, "apiKey", apiKey);
        ReflectionTestUtils.setField(client, "model", model);
        GeminiExtractionService s =
            new GeminiExtractionService(upload, produto, cliente, conversao, preco, mapper, client);
        return s;
      };
}
