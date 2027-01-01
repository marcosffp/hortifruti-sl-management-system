package com.hortifruti.sl.hortifruti.service.invoice;

import com.hortifruti.sl.hortifruti.dto.invoice.IssueInvoiceRequest;
import com.hortifruti.sl.hortifruti.dto.invoice.ItemRequest;
import com.hortifruti.sl.hortifruti.service.invoice.annulment.AnnulmentInvoicePayload;
import com.hortifruti.sl.hortifruti.service.invoice.factory.IbsCbsClassificador;
import com.hortifruti.sl.hortifruti.service.invoice.factory.InvoicePayload;
import com.hortifruti.sl.hortifruti.support.GoldenSupport;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** Caracterização (texto exato) dos payloads enviados à Focus NFe. */
class FocusPayloadGoldenTest {

  @Test
  void emissaoComBigDecimalEZerosAEsquerda() throws Exception {
    String[][] itens = {
      {"3", "12.99", "38.9700"},
      {"2.365", "16.99", "40.1814"},
      {"0.605", "5.99", "3.6240"},
      {"1", "15.00", "15.0000"},
      {"1000000.5", "0.01", "10000.0050"}
    };
    List<ItemRequest> items = new ArrayList<>();
    for (String[] i : itens) {
      items.add(
          new ItemRequest(
              "1",
              "ITEM ÁÇ",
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
        new InvoicePayload(new IbsCbsClassificador()).buildFocusNfePayload(request, "ref-1");
    GoldenSupport.check("focus-emissao", semRelogio(json));
  }

  @Test
  void anulacao() throws Exception {
    ObjectMapper m = new ObjectMapper();
    AnnulmentInvoicePayload b = new AnnulmentInvoicePayload();
    ReflectionTestUtils.setField(b, "focusNfeCnpjEmitente", "27540906000155");
    JsonNode original =
        m.readTree(
            """
            {"cnpj_destinatario":"60532103000124","nome_destinatario":"ALIMED SAÚDE LTDA",
             "uf_destinatario":"MG","cfop_invalido_ignorado":"x","ibs_cbs_base_calculo":"314.21",
             "items":[{"numero_item":9,"codigo_produto":"166","descricao":"UVA ROSADA",
             "codigo_ncm":"08061000","cfop":"5102","unidade_comercial":"KG",
             "quantidade_comercial":"2.0000","valor_unitario_comercial":"13.0000",
             "valor_bruto":"26.00","icms_situacao_tributaria":"102","icms_origem":"0",
             "pis_situacao_tributaria":"49","cofins_situacao_tributaria":"49","cbs_valor":"0.09"}]}
            """);
    String key = "31261127540906000155550010000011991983428932";
    GoldenSupport.check("focus-anulacao", semRelogio(b.build(original, "1199", key)));
    GoldenSupport.check(
        "focus-anulacao-total",
        semRelogio(b.build(original, "1199", key, new BigDecimal("26.09"))));
  }

  /** data_emissao é o relógio no momento da geração: não faz parte do contrato comparável. */
  private static String semRelogio(String json) {
    return json.replaceAll("\"data_emissao\":\"[^\"]*\"", "\"data_emissao\":\"<agora>\"");
  }
}
