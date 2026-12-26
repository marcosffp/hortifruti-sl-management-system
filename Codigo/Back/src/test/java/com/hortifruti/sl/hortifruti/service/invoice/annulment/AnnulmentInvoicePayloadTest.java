package com.hortifruti.sl.hortifruti.service.invoice.annulment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hortifruti.sl.hortifruti.exception.invoice.InvoiceException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

class AnnulmentInvoicePayloadTest {

  private static final String KEY = "31261127540906000155550010000011991983428932";
  private final ObjectMapper mapper = new ObjectMapper();
  private AnnulmentInvoicePayload builder;

  @BeforeEach
  void setUp() {
    builder = new AnnulmentInvoicePayload();
    ReflectionTestUtils.setField(builder, "focusNfeCnpjEmitente", "27540906000155");
  }

  private JsonNode original() throws Exception {
    return mapper.readTree(
        """
        {
          "cnpj_destinatario": "60532103000124",
          "nome_destinatario": "ALIMED SAUDE E ALIMENTACAO LTDA",
          "uf_destinatario": "MG",
          "cfop_invalido_ignorado": "x",
          "ibs_cbs_base_calculo": "314.21",
          "items": [
            {"numero_item": 9, "codigo_produto": "166", "descricao": "UVA ROSADA",
             "codigo_ncm": "08061000", "cfop": "5102", "unidade_comercial": "KG",
             "quantidade_comercial": "2.0000", "valor_unitario_comercial": "13.0000",
             "valor_bruto": "26.00", "icms_situacao_tributaria": "102", "icms_origem": "0",
             "pis_situacao_tributaria": "49", "cofins_situacao_tributaria": "49",
             "cbs_valor": "0.09"}
          ]
        }
        """);
  }

  @Test
  void buildsEntradaNoteWithAccountantRules() throws Exception {
    JsonNode payload = mapper.readTree(builder.build(original(), "1199", KEY));

    assertThat(payload.get("tipo_documento").asText()).isEqualTo("0");
    assertThat(payload.get("finalidade_emissao").asText()).isEqualTo("4");
    assertThat(payload.get("natureza_operacao").asText())
        .isEqualTo("Devolução de venda por destinatário informado incorretamente");
    assertThat(payload.get("cnpj_emitente").asText()).isEqualTo("27540906000155");
    assertThat(payload.get("cnpj_destinatario").asText()).isEqualTo("60532103000124");
    assertThat(payload.has("cfop_invalido_ignorado")).isFalse();
    assertThat(payload.has("numero")).isFalse();
    assertThat(payload.has("serie")).isFalse();
    assertThat(payload.get("notas_referenciadas").get(0).get("chave_nfe").asText()).isEqualTo(KEY);
    assertThat(payload.get("informacoes_adicionais_contribuinte").asText())
        .isEqualTo(
            "Documento fiscal emitido para anulação dos efeitos da NF-e nº 1199, chave de acesso "
                + KEY
                + ", emitida com erro na identificação do destinatário.");
    assertThat(payload.get("ibs_cbs_base_calculo").asText()).isEqualTo("314.21");
  }

  @Test
  void copiesItemsAndOverridesFiscalFields() throws Exception {
    JsonNode item = mapper.readTree(builder.build(original(), "1199", KEY)).get("items").get(0);

    assertThat(item.get("numero_item").asInt()).isEqualTo(1);
    assertThat(item.get("descricao").asText()).isEqualTo("UVA ROSADA");
    assertThat(item.get("valor_bruto").asText()).isEqualTo("26.00");
    assertThat(item.get("quantidade_comercial").asText()).isEqualTo("2.0000");
    assertThat(item.get("cbs_valor").asText()).isEqualTo("0.09");
    assertThat(item.get("icms_origem").asText()).isEqualTo("0");
    assertThat(item.get("cfop").asText()).isEqualTo("1202");
    assertThat(item.get("icms_situacao_tributaria").asText()).isEqualTo("900");
    assertThat(item.get("pis_situacao_tributaria").asText()).isEqualTo("99");
    assertThat(item.get("cofins_situacao_tributaria").asText()).isEqualTo("99");
  }

  @Test
  void failsWhenOriginalHasNoItems() throws Exception {
    JsonNode empty = mapper.readTree("{\"cnpj_destinatario\": \"60532103000124\"}");
    assertThatThrownBy(() -> builder.build(empty, "1199", KEY))
        .isInstanceOf(InvoiceException.class)
        .hasMessageContaining("itens");
  }

  @Test
  void alignsTotalWithOriginalWhenItemsRoundedUpOneCent() throws Exception {
    // NF 1199: itens arredondados somam 314,22, mas o total da original é 314,21.
    String[][] rows = {
      {"2.0000", "13.00", "26.00"}, {"1.0500", "10.99", "11.54"}, {"2.0000", "21.00", "42.00"},
      {"2.0200", "5.99", "12.10"}, {"5.0000", "3.00", "15.00"}, {"10.1650", "3.99", "40.56"},
      {"7.0750", "7.99", "56.53"}, {"2.0000", "2.50", "5.00"}, {"9.2150", "3.99", "36.77"},
      {"1.2150", "4.99", "6.06"}, {"14.4500", "3.99", "57.66"}, {"2.0000", "2.50", "5.00"}
    };
    StringBuilder items = new StringBuilder();
    for (String[] r : rows) {
      if (items.length() > 0) items.append(",");
      items.append(
          "{\"quantidade_comercial\":\"%s\",\"valor_unitario_comercial\":\"%s\",\"valor_bruto\":\"%s\",\"ibs_cbs_base_calculo\":\"%s\"}"
              .formatted(r[0], r[1], r[2], r[2]));
    }
    JsonNode req =
        mapper.readTree("{\"ibs_cbs_base_calculo\":\"314.22\",\"items\":[" + items + "]}");

    JsonNode payload =
        mapper.readTree(builder.build(req, "1199", KEY, new java.math.BigDecimal("314.21")));

    java.math.BigDecimal sum = java.math.BigDecimal.ZERO;
    for (JsonNode item : payload.get("items")) {
      sum = sum.add(new java.math.BigDecimal(item.get("valor_bruto").asText()));
    }
    assertThat(sum).isEqualByComparingTo("314.21");
    // O ajuste cai no item com maior sobra de arredondamento (abóbora moranga: 57,6555 → 57,66).
    assertThat(payload.get("items").get(10).get("valor_bruto").asText()).isEqualTo("57.65");
    assertThat(payload.get("items").get(10).get("ibs_cbs_base_calculo").asText())
        .isEqualTo("57.65");
    assertThat(payload.get("items").get(0).get("valor_bruto").asText()).isEqualTo("26.00");
    assertThat(payload.get("ibs_cbs_base_calculo").asText()).isEqualTo("314.21");
  }

  @Test
  void doesNotTouchItemsWhenTotalAlreadyMatchesOrDiffersTooMuch() throws Exception {
    JsonNode req =
        mapper.readTree(
            "{\"items\":[{\"quantidade_comercial\":\"2\",\"valor_unitario_comercial\":\"13.00\",\"valor_bruto\":\"26.00\"}]}");

    JsonNode same =
        mapper.readTree(builder.build(req, "1", KEY, new java.math.BigDecimal("26.00")));
    JsonNode far = mapper.readTree(builder.build(req, "1", KEY, new java.math.BigDecimal("40.00")));
    JsonNode none = mapper.readTree(builder.build(req, "1", KEY));

    for (JsonNode p : new JsonNode[] {same, far, none}) {
      assertThat(p.get("items").get(0).get("valor_bruto").asText()).isEqualTo("26.00");
    }
  }
}
