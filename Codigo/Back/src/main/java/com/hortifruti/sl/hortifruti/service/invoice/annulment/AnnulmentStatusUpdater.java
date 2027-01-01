package com.hortifruti.sl.hortifruti.service.invoice.annulment;

import com.hortifruti.sl.hortifruti.integration.focus.FocusNfeApiClient;
import com.hortifruti.sl.hortifruti.model.invoice.AnnulmentStatus;
import com.hortifruti.sl.hortifruti.model.invoice.FiscalNoteAnnulment;
import com.hortifruti.sl.hortifruti.repository.invoice.FiscalNoteAnnulmentRepository;
import com.hortifruti.sl.hortifruti.service.invoice.FiscalNoteXmlStorageService;
import java.io.IOException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Consulta a Focus NFe e grava na anulação o status de autorização, o número/chave da nota de
 * entrada e o motivo de uma eventual rejeição. Usado tanto pelo job assíncrono quanto pela consulta
 * manual.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class AnnulmentStatusUpdater {

  private static final int COMPLETE = 1;

  private final FocusNfeApiClient focusNfeApiClient;
  private final FiscalNoteAnnulmentRepository repository;

  @org.springframework.beans.factory.annotation.Qualifier("integrationObjectMapper")
  private final ObjectMapper objectMapper;

  private final FiscalNoteXmlStorageService xmlStorageService;

  /** Retorna a anulação atualizada; mantém PROCESSING se a Focus ainda não decidiu. */
  public FiscalNoteAnnulment refresh(FiscalNoteAnnulment annulment) throws IOException {
    JsonNode node =
        objectMapper.readTree(
            focusNfeApiClient.sendGetRequest(annulment.getAnnulmentRef(), COMPLETE));
    return apply(annulment, node);
  }

  public FiscalNoteAnnulment apply(FiscalNoteAnnulment annulment, JsonNode node) {
    String status = node.path("status").asText("");

    if (status.contains("autorizado")) {
      annulment.applyStatus(AnnulmentStatus.AUTHORIZED);
      annulment.setAnnulmentNumber(textOrNull(node, "numero"));
      annulment.setAnnulmentAccessKey(digitsOrNull(node.path("chave_nfe").asText(null)));
    } else if (isRejected(status)) {
      annulment.applyStatus(AnnulmentStatus.REJECTED);
    } else {
      return annulment;
    }

    annulment.setSefazStatus(textOrNull(node, "status_sefaz"));
    annulment.setSefazMessage(truncate(buildMessage(node, status), 1000));
    FiscalNoteAnnulment saved = repository.save(annulment);
    if (saved.getStatus() == AnnulmentStatus.AUTHORIZED) {
      storeAuthorizedNote(saved, node);
    }
    return saved;
  }

  /**
   * Guarda XML/DANFE da NF-e de entrada no mesmo armazenamento das demais notas, para que ela entre
   * na consulta de XMLs e no ZIP do relatório fiscal do período. Idempotente.
   */
  public void storeAuthorizedNote(FiscalNoteAnnulment annulment, JsonNode node) {
    // A resposta do POST (emissão síncrona) não traz requisicao_nota_fiscal — sem ela o nome do
    // remetente e o valor total saem vazios. Sempre relê a nota completa antes de salvar.
    node = fetchComplete(annulment.getAnnulmentRef(), node);
    String recipient =
        node.path("requisicao_nota_fiscal").path("nome_destinatario").asText("").trim();
    String label =
        (recipient.isEmpty() ? "" : recipient + " ")
            + "(anulação NF-e "
            + annulment.getOriginalNumber()
            + ")";
    xmlStorageService.saveAuthorizedNote(annulment.getAnnulmentRef(), node, label);
  }

  private JsonNode fetchComplete(String ref, JsonNode fallback) {
    try {
      JsonNode full = objectMapper.readTree(focusNfeApiClient.sendGetRequest(ref, COMPLETE));
      return full != null && full.has("status") ? full : fallback;
    } catch (Exception e) {
      log.warn(
          "[Annulment] Não foi possível reler a nota completa ref={}: {}", ref, e.getMessage());
      return fallback;
    }
  }

  public static boolean isRejected(String status) {
    return status != null
        && (status.contains("erro") || status.contains("denegado") || status.contains("cancelado"));
  }

  private static String buildMessage(JsonNode node, String status) {
    String message = node.path("mensagem_sefaz").asText("");
    JsonNode erros = node.path("erros");
    if (erros.isArray() && !erros.isEmpty()) {
      StringBuilder sb = new StringBuilder(message);
      for (JsonNode erro : erros) {
        if (sb.length() > 0) sb.append(" | ");
        String campo = erro.path("campo").asText("");
        sb.append(campo.isEmpty() ? "" : campo + ": ").append(erro.path("mensagem").asText(""));
      }
      message = sb.toString();
    }
    return message.isBlank() ? "Status Focus NFe: " + status : message;
  }

  private static String textOrNull(JsonNode node, String field) {
    String value = node.path(field).asText("");
    return value.isBlank() ? null : value;
  }

  static String digitsOrNull(String value) {
    if (value == null) return null;
    String digits = value.replaceAll("\\D", "");
    return digits.isEmpty() ? null : digits;
  }

  private static String truncate(String value, int max) {
    return value.length() <= max ? value : value.substring(0, max);
  }
}
