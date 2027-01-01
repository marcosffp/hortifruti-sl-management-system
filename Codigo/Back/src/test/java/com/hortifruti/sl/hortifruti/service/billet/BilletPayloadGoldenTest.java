package com.hortifruti.sl.hortifruti.service.billet;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.hortifruti.sl.hortifruti.dto.billet.BilletRequest;
import com.hortifruti.sl.hortifruti.dto.billet.BilletRequestSimplified;
import com.hortifruti.sl.hortifruti.dto.billet.Pagador;
import com.hortifruti.sl.hortifruti.integration.sicoob.BilletHttpClient;
import com.hortifruti.sl.hortifruti.support.GoldenSupport;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import tools.jackson.databind.JsonNode;

/** Caracterização do JSON de emissão de boleto enviado ao Sicoob (NON_NULL/NON_EMPTY). */
class BilletPayloadGoldenTest {

  @Test
  void jsonDeEmissaoOmiteNulosEVazios() throws Exception {
    GoldenSupport.check("billet-emissao", emitir("1234.50"));
  }

  /** Escala do BigDecimal no JSON do boleto: o Jackson 2 removia zeros finais do JsonNode. */
  @Test
  void valorDoBoletoMantemEscalaDoJackson2() throws Exception {
    StringBuilder sb = new StringBuilder();
    for (String v :
        new String[] {
          "1234.50",
          "1000.00",
          "0.10",
          "15",
          "15.00",
          "0.00",
          "99.995",
          "100",
          "2500.5000",
          "0.0001",
          "123456789012.34",
          "-1234.50",
          "-1000.00",
          "-0.10",
          "-0.00",
          "-15",
          "-99.995"
        }) {
      sb.append(v)
          .append(" -> ")
          .append(emitir(v).replaceAll(".*\"valor\":([^,]*),.*", "$1"))
          .append('\n');
    }
    GoldenSupport.check("billet-emissao-valores", sb.toString());
  }

  private String emitir(String valor) throws Exception {
    BilletFactory factory = mock(BilletFactory.class);
    BilletHttpClient http = mock(BilletHttpClient.class);
    BilletConstants constants = mock(BilletConstants.class);
    when(constants.getBASE_URL()).thenReturn("https://x/");
    BilletRequest req =
        new BilletRequest(
            123,
            1,
            456,
            "DM",
            "2026-12-15",
            "SEU-1",
            2,
            2,
            new BigDecimal(valor),
            "2027-01-15",
            0,
            null,
            3,
            1,
            new Pagador("12345678901", "JOÃO DA SILVA", "", "Centro", null, "30000000", "MG"),
            Boolean.TRUE);
    when(factory.createCompleteBoletoRequest(any())).thenReturn(req);
    when(http.post(anyString(), any())).thenThrow(new IllegalStateException("para aqui"));
    BilletIssue issue = new BilletIssue(factory, null, constants, http, null, null);
    try {
      issue.issueBillet(mock(BilletRequestSimplified.class));
    } catch (RuntimeException expected) {
      // o que importa é o JSON capturado
    }
    ArgumentCaptor<JsonNode> cap = ArgumentCaptor.forClass(JsonNode.class);
    verify(http).post(anyString(), cap.capture());
    return cap.getValue().toString();
  }
}
