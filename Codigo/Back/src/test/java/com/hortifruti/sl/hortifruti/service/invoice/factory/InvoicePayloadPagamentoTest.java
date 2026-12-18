package com.hortifruti.sl.hortifruti.service.invoice.factory;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hortifruti.sl.hortifruti.dto.invoice.IssueInvoiceRequest;
import com.hortifruti.sl.hortifruti.dto.invoice.ItemRequest;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Regressão da rejeição Sefaz 866 (pagamento maior que o total da nota): valor_bruto com 4 casas
 * fazia a soma crua dos itens (500,0038) divergir do total arredondado (500,00).
 */
class InvoicePayloadPagamentoTest {

  // {quantidade, valor unitário, valor_bruto com 4 casas como enviado antes da correção}
  private static final String[][] ITENS = {
    {"3", "12.99", "38.9700"}, {"2.365", "16.99", "40.1814"}, {"2", "8.90", "17.8000"},
    {"1.905", "5.99", "11.4110"}, {"3.9", "8.99", "35.0610"}, {"1.57", "14.99", "23.5343"},
    {"1", "39.17", "39.1700"}, {"1", "15.00", "15.0000"}, {"2.91", "22.99", "66.9009"},
    {"1.32", "2.49", "3.2868"}, {"1.35", "5.99", "8.0865"}, {"2.7", "3.49", "9.4230"},
    {"1.355", "7.99", "10.8265"}, {"1", "13.00", "13.0000"}, {"0.605", "5.99", "3.6240"},
    {"2.495", "8.99", "22.4301"}, {"2.915", "6.99", "20.3759"}, {"0.57", "39.90", "22.7430"},
    {"2.2", "5.99", "13.1780"}, {"4", "6.50", "26.0000"}, {"4", "10.90", "43.6000"},
    {"3.86", "3.99", "15.4014"},
  };

  @Test
  void valorBrutoComDuasCasasESomaIgualAoTotal() throws Exception {
    List<ItemRequest> items = new ArrayList<>();
    for (String[] i : ITENS) {
      items.add(
          new ItemRequest(
              "1",
              "ITEM",
              "07020000",
              "5102",
              "KG",
              new BigDecimal(i[0]),
              new BigDecimal(i[1]),
              new BigDecimal(i[2]),
              null,
              null,
              null,
              "102",
              "0",
              "01",
              "01"));
    }
    IssueInvoiceRequest request = new IssueInvoiceRequest(1L, "Venda", null, null, items, null);

    String json =
        new InvoicePayload(new IbsCbsClassificador()).buildFocusNfePayload(request, "ref");
    JsonNode root = new ObjectMapper().readTree(json);

    BigDecimal somaItens = BigDecimal.ZERO;
    for (JsonNode item : root.get("items")) {
      BigDecimal bruto = item.get("valor_bruto").decimalValue();
      assertEquals(
          0,
          bruto.setScale(2, java.math.RoundingMode.HALF_UP).compareTo(bruto),
          "valor_bruto deve ter no máximo 2 casas");
      somaItens = somaItens.add(bruto);
    }
    assertEquals(0, new BigDecimal("500.00").compareTo(somaItens));

    // vNFTot = produtos + IBS + CBS (nesta nota: 500,00 + 0,06 + 0,49), nunca só os impostos.
    BigDecimal ibs = root.get("ibs_valor_total").decimalValue();
    BigDecimal cbs = root.get("cbs_valor_total").decimalValue();
    BigDecimal vNFTot = root.get("ibs_cbs_is_valor_total").decimalValue();
    assertEquals(0, somaItens.add(ibs).add(cbs).compareTo(vNFTot));
    assertEquals(true, vNFTot.compareTo(somaItens) >= 0, "vNFTot não pode ser menor que o total");
  }
}
