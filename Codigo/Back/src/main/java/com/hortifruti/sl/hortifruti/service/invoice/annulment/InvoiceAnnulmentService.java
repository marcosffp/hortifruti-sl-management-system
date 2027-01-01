package com.hortifruti.sl.hortifruti.service.invoice.annulment;

import com.hortifruti.sl.hortifruti.dto.invoice.AnnulmentResponse;
import com.hortifruti.sl.hortifruti.exception.invoice.InvoiceException;
import com.hortifruti.sl.hortifruti.integration.focus.FocusFile;
import com.hortifruti.sl.hortifruti.integration.focus.FocusNfeApiClient;
import com.hortifruti.sl.hortifruti.model.invoice.AnnulmentStatus;
import com.hortifruti.sl.hortifruti.model.invoice.FiscalNoteAnnulment;
import com.hortifruti.sl.hortifruti.repository.invoice.FiscalNoteAnnulmentRepository;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Emite a NF-e de entrada que anula os efeitos de uma NF-e de venda emitida com destinatário
 * incorreto. Não altera a nota original: só a lê na Focus NFe e grava o vínculo em {@link
 * FiscalNoteAnnulment}.
 *
 * <p>Não é {@code @Transactional}: a chamada HTTP à Focus NFe não deve segurar uma transação. A
 * proteção contra duplicidade é a UNIQUE (original_ref, active_slot), gravada ANTES do POST.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class InvoiceAnnulmentService {

  private static final int COMPLETE = 1;
  private static final Pattern VNF = Pattern.compile("<vNF>([0-9]+(?:\\.[0-9]+)?)</vNF>");

  private final FocusNfeApiClient focusNfeApiClient;
  private final AnnulmentInvoicePayload payloadBuilder;
  private final AnnulmentStatusUpdater statusUpdater;
  private final AnnulmentPoller poller;
  private final FiscalNoteAnnulmentRepository repository;

  @org.springframework.beans.factory.annotation.Qualifier("integrationObjectMapper")
  private final ObjectMapper objectMapper;

  public AnnulmentResponse annul(String originalRef) {
    if (originalRef == null || originalRef.isBlank()) {
      throw new InvoiceException("Referência da NF-e original é obrigatória.");
    }

    repository
        .findByOriginalRefAndActiveSlot(originalRef, 1)
        .ifPresent(
            existing -> {
              throw new InvoiceException(
                  "Já existe uma NF-e de anulação para a nota "
                      + existing.getOriginalNumber()
                      + " (ref "
                      + existing.getAnnulmentRef()
                      + ", status "
                      + existing.getStatus()
                      + ").");
            });

    JsonNode original = fetch(originalRef);
    String originalStatus = original.path("status").asText("");
    if (!originalStatus.equals("autorizado")) {
      throw new InvoiceException(
          "A NF-e original precisa estar autorizada para ser anulada (status atual: "
              + originalStatus
              + ").");
    }
    String originalNumber = original.path("numero").asText("");
    String originalKey =
        AnnulmentStatusUpdater.digitsOrNull(original.path("chave_nfe").asText(null));
    if (originalNumber.isBlank() || originalKey == null || originalKey.length() != 44) {
      throw new InvoiceException(
          "Não foi possível obter número e chave de acesso (44 dígitos) da NF-e original.");
    }

    String payload =
        payloadBuilder.build(
            original.path("requisicao_nota_fiscal"),
            originalNumber,
            originalKey,
            resolveOriginalTotal(original));

    // Grava o vínculo antes do POST: se duas requisições chegarem juntas, só uma passa na UNIQUE.
    FiscalNoteAnnulment annulment = reserve(originalRef, originalNumber, originalKey);

    try {
      JsonNode response = send(annulment.getAnnulmentRef(), payload);
      annulment = statusUpdater.apply(annulment, response);
    } catch (RuntimeException e) {
      annulment = handleSendFailure(annulment, e);
    }

    if (annulment.getStatus() == AnnulmentStatus.PROCESSING) {
      try {
        poller.poll(annulment.getAnnulmentRef());
      } catch (RuntimeException rejected) {
        // Executor saturado: a anulação já foi aceita pela Focus. Sem o poller, o status é
        // atualizado sob demanda em get(annulmentRef) — não pode virar erro para o usuário.
        log.warn(
            "Não foi possível agendar o acompanhamento da anulação {}: {}",
            annulment.getAnnulmentRef(),
            rejected.getMessage());
      }
    }
    return AnnulmentResponse.from(annulment);
  }

  /** Consulta a anulação; se ainda estiver em processamento, atualiza o status na Focus NFe. */
  public AnnulmentResponse get(String annulmentRef) {
    FiscalNoteAnnulment annulment =
        repository
            .findByAnnulmentRef(annulmentRef)
            .orElseThrow(() -> new InvoiceException("Anulação não encontrada: " + annulmentRef));
    // PROCESSING: atualiza na Focus. AUTHORIZED: garante que XML/DANFE foram guardados (rede de
    // segurança caso o salvamento logo após a autorização tenha falhado).
    if (annulment.getStatus() != AnnulmentStatus.REJECTED) {
      try {
        annulment = statusUpdater.refresh(annulment);
      } catch (Exception e) {
        log.warn("[Annulment] Falha ao atualizar ref={}: {}", annulmentRef, e.getMessage());
      }
    }
    return AnnulmentResponse.from(annulment);
  }

  public List<AnnulmentResponse> listByOriginal(String originalRef) {
    return repository.findByOriginalRefOrderByCreatedAtDesc(originalRef).stream()
        .map(AnnulmentResponse::from)
        .toList();
  }

  /**
   * Total (vNF) da nota original: lido do XML autorizado (fonte de verdade); se indisponível, do
   * {@code valor_total} da consulta. {@code null} se nenhum dos dois estiver disponível — aí os
   * itens são copiados sem ajuste.
   */
  private BigDecimal resolveOriginalTotal(JsonNode original) {
    try {
      String xmlPath = original.path("caminho_xml_nota_fiscal").asText("");
      if (!xmlPath.isBlank()) {
        byte[] xml = focusNfeApiClient.downloadFile(xmlPath, FocusFile.XML);
        if (xml != null) {
          Matcher m = VNF.matcher(new String(xml, StandardCharsets.UTF_8));
          if (m.find()) return new BigDecimal(m.group(1));
        }
      }
    } catch (Exception e) {
      log.warn("[Annulment] Não foi possível ler o vNF do XML original: {}", e.getMessage());
    }
    try {
      String total = original.path("requisicao_nota_fiscal").path("valor_total").asText("");
      return total.isBlank() ? null : new BigDecimal(total);
    } catch (Exception e) {
      return null;
    }
  }

  private FiscalNoteAnnulment reserve(String originalRef, String number, String key) {
    FiscalNoteAnnulment annulment =
        FiscalNoteAnnulment.builder()
            .originalRef(originalRef)
            .originalNumber(number)
            .originalAccessKey(key)
            .annulmentRef(UUID.randomUUID().toString())
            .build();
    annulment.applyStatus(AnnulmentStatus.PROCESSING);
    try {
      return repository.saveAndFlush(annulment);
    } catch (DataIntegrityViolationException e) {
      throw new InvoiceException(
          "Já existe uma NF-e de anulação em andamento para a nota " + number + ".", e);
    }
  }

  private JsonNode send(String annulmentRef, String payload) {
    try {
      return objectMapper.readTree(focusNfeApiClient.sendRequest(annulmentRef, payload));
    } catch (RuntimeException e) {
      throw e;
    } catch (Exception e) {
      throw new InvoiceException("Resposta inválida da Focus NFe: " + e.getMessage(), e);
    }
  }

  /**
   * Não sabemos se a Focus processou o POST antes da falha (ex: timeout). Como a ref é nossa,
   * consultamos: se ela já a conhece, a nota existe e seguimos acompanhando; senão libera a nota
   * original para nova tentativa e propaga o erro (com o motivo da Focus NFe, ex: 422).
   */
  private FiscalNoteAnnulment handleSendFailure(FiscalNoteAnnulment annulment, RuntimeException e) {
    try {
      JsonNode node = fetch(annulment.getAnnulmentRef());
      if (!node.path("status").asText("").isBlank()) {
        log.warn(
            "[Annulment] POST falhou ({}), mas a Focus já conhece ref={}",
            e.getMessage(),
            annulment.getAnnulmentRef());
        return statusUpdater.apply(annulment, node);
      }
    } catch (Exception reconcileError) {
      log.warn(
          "[Annulment] Reconciliação falhou para ref={}: {}",
          annulment.getAnnulmentRef(),
          reconcileError.getMessage());
    }
    annulment.applyStatus(AnnulmentStatus.REJECTED);
    annulment.setSefazMessage(truncate("Falha no envio à Focus NFe: " + rootMessage(e)));
    repository.save(annulment);
    throw new InvoiceException("Erro ao emitir a NF-e de anulação: " + rootMessage(e), e);
  }

  private JsonNode fetch(String ref) {
    try {
      return objectMapper.readTree(focusNfeApiClient.sendGetRequest(ref, COMPLETE));
    } catch (InvoiceException e) {
      throw e;
    } catch (Exception e) {
      throw new InvoiceException("Erro ao consultar a NF-e " + ref + ": " + e.getMessage(), e);
    }
  }

  private static String rootMessage(Throwable e) {
    Throwable t = e;
    while (t.getCause() != null) t = t.getCause();
    return t.getMessage() != null ? t.getMessage() : e.getMessage();
  }

  private static String truncate(String value) {
    return value.length() <= 1000 ? value : value.substring(0, 1000);
  }
}
