package com.hortifruti.sl.hortifruti.service.billet;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.hortifruti.sl.hortifruti.dto.billet.BilletRequest;
import com.hortifruti.sl.hortifruti.dto.billet.BilletRequestSimplified;
import com.hortifruti.sl.hortifruti.exception.billet.BilletException;
import com.hortifruti.sl.hortifruti.integration.sicoob.BilletHttpClient;
import com.hortifruti.sl.hortifruti.model.purchase.CombinedScore;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import tools.jackson.databind.JsonNode;

@Slf4j
@Component
@RequiredArgsConstructor
public class BilletIssue {
  private final BilletFactory billetFactory;
  private final PdfCreate pdfCreate;
  private final BilletConstants billetConstants;
  private final BilletHttpClient httpClient;
  private final BilletValidation billetValidation;
  private final BilletInfoCombinedAndClient billetInfoCombinedAndClient;

  public Map<String, Object> issueBillet(BilletRequestSimplified boleto) throws IOException {
    try {
      JsonNode boletoJson = createBilletJson(boleto);
      JsonNode resposta = httpClient.post(billetConstants.getBASE_URL() + "boletos", boletoJson);
      JsonNode resultado = responseApi(resposta);
      Map<String, Object> responseMap = createResponseMap(resultado);
      return responseMap;

    } catch (HttpClientErrorException e) {
      log.error("Erro na requisição para emitir o boleto: {}", e.getResponseBodyAsString());
      throw new BilletException("Erro na requisição para emitir o boleto.", e);
    } catch (IOException e) {
      throw new BilletException("Erro ao processar a resposta da API ao emitir o boleto.", e);
    } catch (Exception e) {
      throw new BilletException("Erro inesperado ao emitir o boleto.", e);
    }
  }

  public BilletPdf issueCopy(Long idCombinedScore) throws IOException {
    CombinedScore combinedScore =
        billetInfoCombinedAndClient.findCombinedScoreById(idCombinedScore);
    billetValidation.validateHasBillet(combinedScore);
    return issueCopyByOurNumber(combinedScore.getOurNumberSicoob());
  }

  /**
   * Emite a 2ª via do boleto direto pelo "nossoNumero", sem depender de um CombinedScore local com
   * {@code hasBillet} já confirmado — usado pela reconciliação em {@code
   * BilletService#generateBillet} para recuperar o PDF quando confirmamos no Sicoob que um boleto
   * já existe antes de termos registrado isso localmente.
   */
  public BilletPdf issueCopyByOurNumber(String nossoNumero) throws IOException {
    String endpoint = buildEndpointIssueCopy(nossoNumero);

    try {
      JsonNode resposta = httpClient.get(endpoint);

      if (resposta == null || resposta.isEmpty()) {
        throw new BilletException("A resposta da API está vazia ou nula.");
      }

      JsonNode resultado = responseApi(resposta);

      String pdfBase64 = resultado.get("pdfBoleto").asText();

      return pdfCreate.createPdf(pdfBase64, "SEGUNDA-VIA-BOL-" + nossoNumero + ".pdf");

    } catch (HttpClientErrorException.NotFound e) {
      throw new BilletException(
          "Boleto não encontrado. Verifique o 'nossoNumero' e tente novamente.", e);
    } catch (IOException e) {
      throw new BilletException(
          "Erro ao processar a resposta da API ao emitir a segunda via do boleto.", e);
    } catch (Exception e) {
      throw new BilletException("Erro inesperado ao emitir a segunda via do boleto.", e);
    }
  }

  private JsonNode createBilletJson(BilletRequestSimplified boleto) {
    BilletRequest boletoCompleto = billetFactory.createCompleteBoletoRequest(boleto);

    tools.jackson.databind.json.JsonMapper mapper =
        tools.jackson.databind.json.JsonMapper.builder()
            .changeDefaultPropertyInclusion(
                i ->
                    JsonInclude.Value.construct(
                        JsonInclude.Include.NON_NULL, JsonInclude.Include.NON_EMPTY))
            // Jackson 2 removia zeros finais do BigDecimal ao montar a árvore (1234.50 -> 1234.5);
            // preserva o JSON enviado ao Sicoob byte a byte (ver BilletPayloadGoldenTest).
            .configure(
                tools.jackson.databind.cfg.JsonNodeFeature.STRIP_TRAILING_BIGDECIMAL_ZEROES, true)
            .build();

    return mapper.valueToTree(boletoCompleto);
  }

  private JsonNode responseApi(JsonNode resposta) {
    if (resposta == null || resposta.isEmpty()) {
      throw new BilletException("A resposta da API está vazia ou nula.");
    }

    JsonNode resultado = resposta.path("resultado");
    if (!resultado.has("pdfBoleto")
        || resultado.get("pdfBoleto").isNull()
        || resultado.get("pdfBoleto").asText().trim().isEmpty()) {
      throw new BilletException("PDF do boleto não encontrado na resposta.");
    }

    return resultado;
  }

  private Map<String, Object> createResponseMap(JsonNode resultado) {
    String pdfBase64 = resultado.get("pdfBoleto").asText();
    String nossoNumero = resultado.path("nossoNumero").asText();
    String seuNumero = resultado.path("seuNumero").asText();

    byte[] pdfBytes = pdfCreate.convertBase64ToBytes(pdfBase64);

    Map<String, Object> responseMap = new HashMap<>();
    responseMap.put("pdf", pdfBytes);
    responseMap.put("nossoNumero", nossoNumero);
    responseMap.put("seuNumero", seuNumero);

    return responseMap;
  }

  private String buildEndpointIssueCopy(String nossoNumero) {
    return String.format(
        billetConstants.getBASE_URL()
            + "boletos/segunda-via?numeroCliente=%d&codigoModalidade=%d&nossoNumero=%s&gerarPdf=true",
        billetConstants.getClientNumber(),
        billetConstants.getMODALITY_CODE(),
        nossoNumero);
  }
}
