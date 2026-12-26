package com.hortifruti.sl.hortifruti.service.invoice.annulment;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hortifruti.sl.hortifruti.exception.invoice.InvoiceException;
import java.math.BigDecimal;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Monta o payload da NF-e de ENTRADA que anula os efeitos de uma NF-e de venda emitida com
 * destinatário incorreto (orientação da contabilidade, issue #484).
 *
 * <p>Parte da requisição da nota original (campo {@code requisicao_nota_fiscal} da consulta
 * completa da Focus NFe): o remetente (campos {@code *_destinatario}), os produtos, as quantidades,
 * os valores e os destaques de IBS/CBS são copiados exatamente como foram emitidos — não são
 * recalculados, para o total bater com a original. Só mudam: tipo (entrada), finalidade (4 -
 * devolução), natureza, CFOP 1202, ICMS CSOSN 900, PIS/COFINS CST 99, a chave referenciada e as
 * informações adicionais. {@code numero}/{@code serie} ficam em branco: a Focus NFe numera pela
 * sequência normal.
 */
@Component
public class AnnulmentInvoicePayload {

  static final String NATUREZA_OPERACAO =
      "Devolução de venda por destinatário informado incorretamente";
  static final String FINALIDADE_DEVOLUCAO = "4";
  static final String CFOP_DEVOLUCAO_VENDA = "1202";
  static final String ICMS_CSOSN_OUTROS = "900";
  static final String PIS_COFINS_CST_OUTRAS = "99";

  private static final List<String> RECIPIENT_FIELDS =
      List.of(
          "cpf_destinatario",
          "cnpj_destinatario",
          "nome_destinatario",
          "telefone_destinatario",
          "email_destinatario",
          "indicador_inscricao_estadual_destinatario",
          "inscricao_estadual_destinatario",
          "logradouro_destinatario",
          "numero_destinatario",
          "complemento_destinatario",
          "bairro_destinatario",
          "municipio_destinatario",
          "uf_destinatario",
          "cep_destinatario",
          "codigo_municipio_destinatario",
          "pais_destinatario",
          "codigo_pais_destinatario");

  private static final List<String> ITEM_FIELDS =
      List.of(
          "codigo_produto",
          "descricao",
          "codigo_ncm",
          "unidade_comercial",
          "quantidade_comercial",
          "valor_unitario_comercial",
          "valor_bruto",
          "unidade_tributavel",
          "quantidade_tributavel",
          "valor_unitario_tributavel",
          "icms_origem",
          "ibs_cbs_situacao_tributaria",
          "ibs_cbs_classificacao_tributaria",
          "ibs_cbs_base_calculo",
          "cbs_aliquota",
          "cbs_valor",
          "ibs_uf_aliquota",
          "ibs_uf_valor",
          "ibs_mun_aliquota",
          "ibs_mun_valor",
          "ibs_valor_total",
          "cbs_percentual_reducao_aliquota",
          "cbs_aliquota_efetiva",
          "ibs_uf_percentual_reducao_aliquota",
          "ibs_uf_aliquota_efetiva",
          "ibs_mun_percentual_reducao_aliquota",
          "ibs_mun_aliquota_efetiva");

  private static final List<String> TOTAL_FIELDS =
      List.of(
          "ibs_cbs_base_calculo",
          "cbs_valor_total",
          "ibs_uf_valor_total",
          "ibs_valor_total",
          "ibs_cbs_is_valor_total");

  private final ObjectMapper objectMapper = new ObjectMapper();

  @Value("${focus.nfe.cnpj.emitente}")
  private String focusNfeCnpjEmitente;

  /**
   * @param requisicao nó {@code requisicao_nota_fiscal} da consulta completa da nota original
   * @param originalNumber número da nota original (ex: "1199")
   * @param originalAccessKey chave de acesso da nota original (44 dígitos)
   */
  public String build(JsonNode requisicao, String originalNumber, String originalAccessKey) {
    return build(requisicao, originalNumber, originalAccessKey, null);
  }

  /**
   * @param originalTotal valor total (vNF) da nota original; quando informado, o total da anulação
   *     é igualado a ele (ver {@link #alignTotal})
   */
  public String build(
      JsonNode requisicao,
      String originalNumber,
      String originalAccessKey,
      BigDecimal originalTotal) {
    try {
      Map<String, Object> payload = new LinkedHashMap<>();

      payload.put("natureza_operacao", NATUREZA_OPERACAO);
      payload.put(
          "data_emissao",
          ZonedDateTime.now(ZoneId.of("America/Sao_Paulo"))
              .format(DateTimeFormatter.ISO_OFFSET_DATE_TIME));
      payload.put("tipo_documento", "0");
      // CFOP de devolução: a Sefaz rejeita (328) se a finalidade não for 4 (devolução).
      payload.put("finalidade_emissao", FINALIDADE_DEVOLUCAO);
      payload.put("presenca_comprador", "9");
      payload.put("modalidade_frete", "9");

      if (focusNfeCnpjEmitente != null && !focusNfeCnpjEmitente.trim().isEmpty()) {
        payload.put("cnpj_emitente", focusNfeCnpjEmitente.trim());
      }

      copyPresent(requisicao, RECIPIENT_FIELDS, payload);
      copyPresent(requisicao, TOTAL_FIELDS, payload);

      List<Map<String, Object>> items = buildItems(requisicao);
      alignTotal(items, payload, originalTotal);
      payload.put("items", items);
      payload.put("notas_referenciadas", List.of(Map.of("chave_nfe", originalAccessKey)));
      payload.put(
          "informacoes_adicionais_contribuinte", buildInfo(originalNumber, originalAccessKey));

      return objectMapper.writeValueAsString(payload);
    } catch (InvoiceException e) {
      throw e;
    } catch (Exception e) {
      throw new InvoiceException("Erro ao construir payload da NF-e de anulação", e);
    }
  }

  /**
   * A nota original pode ter o total diferente da soma dos itens arredondados (ex: 1199 → total
   * 314,21, soma dos itens 314,22, porque o total foi calculado sobre os valores sem arredondar). A
   * anulação precisa ter exatamente o mesmo valor da original, então ajusta os itens em R$ 0,01 por
   * vez até a soma bater, sempre no item cujo valor arredondado mais se afastou de quantidade ×
   * valor unitário — o ajuste fica onde o arredondamento "sobrou" mais. Diferenças grandes (mais de
   * R$ 0,10) não são arredondamento: nesse caso não mexe nos itens.
   */
  static void alignTotal(
      List<Map<String, Object>> items, Map<String, Object> payload, BigDecimal originalTotal) {
    if (originalTotal == null) return;
    BigDecimal cent = new BigDecimal("0.01");
    BigDecimal diff = originalTotal.subtract(sumItems(items));
    if (diff.signum() == 0 || diff.abs().compareTo(new BigDecimal("0.10")) > 0) return;

    int steps = diff.abs().divide(cent).intValue();
    BigDecimal direction = diff.signum() > 0 ? cent : cent.negate();
    for (int i = 0; i < steps; i++) {
      Map<String, Object> target = null;
      BigDecimal bestError = null;
      for (Map<String, Object> item : items) {
        BigDecimal exact = exactValue(item);
        if (exact == null) continue;
        // erro = arredondado - exato. Para reduzir, o maior erro positivo; para aumentar, o menor.
        BigDecimal error = new BigDecimal(item.get("valor_bruto").toString()).subtract(exact);
        BigDecimal score = diff.signum() < 0 ? error : error.negate();
        if (bestError == null || score.compareTo(bestError) > 0) {
          bestError = score;
          target = item;
        }
      }
      if (target == null) return;
      BigDecimal adjusted = new BigDecimal(target.get("valor_bruto").toString()).add(direction);
      target.put("valor_bruto", adjusted.toPlainString());
      if (target.containsKey("ibs_cbs_base_calculo")) {
        target.put("ibs_cbs_base_calculo", adjusted.toPlainString());
      }
    }
    if (payload.containsKey("ibs_cbs_base_calculo")) {
      payload.put("ibs_cbs_base_calculo", sumItems(items).toPlainString());
    }
  }

  private static BigDecimal sumItems(List<Map<String, Object>> items) {
    BigDecimal sum = BigDecimal.ZERO;
    for (Map<String, Object> item : items) {
      Object value = item.get("valor_bruto");
      if (value != null) sum = sum.add(new BigDecimal(value.toString()));
    }
    return sum;
  }

  private static BigDecimal exactValue(Map<String, Object> item) {
    try {
      return new BigDecimal(item.get("quantidade_comercial").toString())
          .multiply(new BigDecimal(item.get("valor_unitario_comercial").toString()));
    } catch (Exception e) {
      return null;
    }
  }

  static String buildInfo(String originalNumber, String originalAccessKey) {
    return "Documento fiscal emitido para anulação dos efeitos da NF-e nº "
        + originalNumber
        + ", chave de acesso "
        + originalAccessKey
        + ", emitida com erro na identificação do destinatário.";
  }

  private List<Map<String, Object>> buildItems(JsonNode requisicao) {
    JsonNode originalItems = requisicao.path("items");
    if (!originalItems.isArray() || originalItems.isEmpty()) {
      originalItems = requisicao.path("itens");
    }
    if (!originalItems.isArray() || originalItems.isEmpty()) {
      throw new InvoiceException(
          "A nota original não retornou itens na consulta da Focus NFe — não é possível gerar a"
              + " anulação.");
    }

    List<Map<String, Object>> items = new ArrayList<>();
    for (JsonNode original : originalItems) {
      Map<String, Object> item = new LinkedHashMap<>();
      item.put("numero_item", items.size() + 1);
      copyPresent(original, ITEM_FIELDS, item);
      item.put("cfop", CFOP_DEVOLUCAO_VENDA);
      item.put("icms_situacao_tributaria", ICMS_CSOSN_OUTROS);
      item.put("pis_situacao_tributaria", PIS_COFINS_CST_OUTRAS);
      item.put("cofins_situacao_tributaria", PIS_COFINS_CST_OUTRAS);
      items.add(item);
    }
    return items;
  }

  private static void copyPresent(
      JsonNode source, List<String> fields, Map<String, Object> target) {
    for (String field : fields) {
      JsonNode value = source.get(field);
      if (value != null && !value.isNull() && !value.asText().isBlank()) {
        target.put(field, value.asText());
      }
    }
  }
}
