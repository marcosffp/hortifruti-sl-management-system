package com.hortifruti.sl.hortifruti.service.invoice;

import com.fasterxml.jackson.databind.JsonNode;
import com.hortifruti.sl.hortifruti.dto.invoice.FiscalNoteXmlExportItem;
import com.hortifruti.sl.hortifruti.dto.invoice.FiscalNoteXmlStorageResponse;
import com.hortifruti.sl.hortifruti.integration.focus.FocusFile;
import com.hortifruti.sl.hortifruti.model.purchase.CombinedScore;
import com.hortifruti.sl.hortifruti.service.purchase.combinedscore.CombinedScoreService;
import java.time.LocalDate;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Fachada de acesso ao XML/DANFE persistido de cada NF-e, para o restante do módulo de invoice.
 * Delega para três colaboradores infra dedicados, cada um com uma responsabilidade só: {@link
 * FiscalNoteFocusNfeClient} (comunicação HTTP com a Focus NFe), {@link FiscalNoteXmlStorageStore}
 * (upload/leitura no R2 + linha no banco, com locking por ref via {@link FiscalNoteRefLock}) e
 * {@link FiscalNoteIssuancePoller} (job assíncrono de polling pós-emissão, incluindo a reversão de
 * {@code hasInvoice} quando a NF é rejeitada).
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class FiscalNoteXmlStorageService {

  private final FiscalNoteIssuancePoller poller;
  private final FiscalNoteXmlStorageStore store;
  private final FiscalNoteFocusNfeClient focusNfeClient;
  private final CombinedScoreService combinedScoreService;

  /** Triggered async right after invoice issuance. Polls until authorized, then saves XML. */
  public void triggerSaveAfterIssuance(String ref) {
    poller.triggerSaveAfterIssuance(ref);
  }

  /**
   * Called from downloadXml as a safety net — saves if not yet persisted.
   *
   * <p><b>Sem transação (Etapa 1).</b> Antes era {@code REQUIRES_NEW}, o que mantinha uma conexão
   * aberta durante a consulta e os downloads na Focus NFe e o upload no R2 — e, chamado por {@code
   * this} em {@link #ensureSaved}/{@link #findByPeriod}, o {@code REQUIRES_NEW} nem era aplicado
   * (auto-invocação, AUD-011). Agora a fase de comunicação (HTTP) é separada da fase de
   * persistência (R2 + linha no banco, em {@link FiscalNoteXmlStorageStore}), e cada escrita roda
   * na transação curta do próprio repositório. Isolamento do chamador (que também não tem
   * transação) deixa de ser necessário: uma falha aqui é best-effort e não pode envenenar nada.
   * Pode ser chamado junto do job de polling para a mesma ref; o store serializa por ref e desfaz o
   * upload no R2 se perder a corrida.
   */
  public void saveIfAbsent(String ref, byte[] xmlBytes) {
    if (store.hasXmlContent(ref)) return;
    try {
      JsonNode rootNode = focusNfeClient.fetchStatus(ref); // HTTP
      NfMetadata metadata = focusNfeClient.extractMetadata(rootNode, ref);
      byte[] danfeBytes = focusNfeClient.downloadDanfeBytesBestEffort(rootNode, ref); // HTTP
      store.persistIfAbsent(ref, new String(xmlBytes), danfeBytes, metadata);
    } catch (Exception e) {
      log.warn(
          "[FiscalNoteXmlStorage] Não foi possível salvar XML como backup para ref={}: {}",
          ref,
          e.getMessage());
    }
  }

  /**
   * Called from DanfeXmlService.downloadDanfe as a safety net — saves the DANFE if not yet
   * persisted. Unlike {@link #saveIfAbsent}, this only touches the {@code danfeObjectKey} field:
   * the row may already exist (XML saved earlier) or not (DANFE requested before XML was ever
   * persisted).
   *
   * <p>Sem transação (ver nota de {@link #saveIfAbsent}).
   */
  public void saveDanfeIfAbsent(String ref, byte[] danfeBytes) {
    store.saveDanfeIfAbsent(ref, danfeBytes);
  }

  /**
   * Reconcilia com a Focus NFe antes de listar: o job assíncrono de emissão ({@link
   * FiscalNoteIssuancePoller}) roda só em memória, então uma NF pode ter sido autorizada na Sefaz
   * (e por isso aparecer, por exemplo, no relatório "Relação de Vendas", que consulta a Focus NFe
   * ao vivo por {@code CombinedScore}) sem que o XML jamais tenha sido persistido aqui — ex.: a
   * aplicação reiniciou no meio da janela de polling. Sem essa reconciliação, a NF fica "invisível"
   * pra sempre nesta listagem e no ZIP de exportação mensal (que usa a mesma consulta), mesmo já
   * emitida de verdade. {@link #ensureSaved} é best-effort e barato quando não há nada pra corrigir
   * ({@link FiscalNoteXmlStorageStore#hasXmlContent} evita a chamada HTTP nesse caso).
   *
   * <p>Sem transação: a reconciliação faz HTTP por ref e cada persistência já é atômica.
   */
  public List<FiscalNoteXmlStorageResponse> findByPeriod(LocalDate startDate, LocalDate endDate) {
    reconcileMissingXmls(startDate, endDate);
    return store.findByPeriod(startDate, endDate);
  }

  /** Igual a {@link #findByPeriod}, mas inclui NFs canceladas. Usado só na exportação fiscal. */
  public List<FiscalNoteXmlExportItem> findAllByPeriodForExport(
      LocalDate startDate, LocalDate endDate) {
    reconcileMissingXmls(startDate, endDate);
    return store.findAllByPeriodForExport(startDate, endDate);
  }

  private void reconcileMissingXmls(LocalDate startDate, LocalDate endDate) {
    for (CombinedScore combinedScore :
        combinedScoreService.getCombinedScoresWithInvoice(startDate, endDate)) {
      String ref = combinedScore.getInvoiceRef();
      if (ref != null && !ref.isBlank()) {
        ensureSaved(ref);
      }
    }
  }

  /**
   * Garante que o XML dessa ref esteja persistido, buscando ao vivo na Focus NFe se ainda faltar.
   * Best-effort: uma falha aqui (nota ainda processando, erro de rede, etc.) não pode propagar — é
   * chamado num loop de reconciliação onde uma ref problemática não pode impedir as demais.
   *
   * <p>Sem transação (ver nota de {@link #saveIfAbsent}).
   */
  public void ensureSaved(String ref) {
    if (store.hasXmlContent(ref)) return;
    try {
      JsonNode rootNode = focusNfeClient.fetchStatus(ref); // HTTP
      if (!rootNode.path("status").asText().contains("autorizado")) {
        return;
      }
      DownloadedNote note = downloadAuthorizedNote(ref, rootNode, null); // HTTP
      if (note == null) {
        return;
      }
      persist(ref, note); // R2 + banco
    } catch (Exception e) {
      log.warn(
          "[FiscalNoteXmlStorage] Não foi possível reconciliar XML faltante para ref={}: {}",
          ref,
          e.getMessage());
    }
  }

  /** Resultado da fase HTTP: tudo que a fase de persistência precisa, sem mais rede. */
  private record DownloadedNote(byte[] xml, byte[] danfe, NfMetadata metadata) {}

  /**
   * Fase de COMUNICAÇÃO (só HTTP, nenhuma escrita): baixa XML e DANFE e extrai os metadados.
   * Devolve {@code null} se o XML ainda não está disponível. {@code clientNameOverride} substitui o
   * nome do cliente (NF de anulação, sem agrupamento).
   */
  private DownloadedNote downloadAuthorizedNote(
      String ref, JsonNode rootNode, String clientNameOverride) {
    String xmlPath = rootNode.path("caminho_xml_nota_fiscal").asText();
    if (xmlPath == null || xmlPath.isBlank()) {
      log.warn("[FiscalNoteXmlStorage] XML ainda indisponível para ref={}", ref);
      return null;
    }
    byte[] xmlBytes = focusNfeClient.downloadFileBytes(xmlPath, FocusFile.XML);
    if (xmlBytes == null || xmlBytes.length == 0) {
      log.warn("[FiscalNoteXmlStorage] Download do XML vazio para ref={}", ref);
      return null;
    }
    byte[] danfeBytes = focusNfeClient.downloadDanfeBytesBestEffort(rootNode, ref);
    NfMetadata extracted = focusNfeClient.extractMetadata(rootNode, ref);
    NfMetadata metadata =
        clientNameOverride == null
            ? extracted
            : new NfMetadata(
                extracted.nfNumber(),
                clientNameOverride,
                extracted.totalValue(),
                extracted.issuedAt());
    return new DownloadedNote(xmlBytes, danfeBytes, metadata);
  }

  /** Fase de PERSISTÊNCIA (R2 + linha no banco), sem HTTP; serializada por ref no store. */
  private void persist(String ref, DownloadedNote note) {
    store.persistIfAbsent(ref, new String(note.xml()), note.danfe(), note.metadata());
  }

  /**
   * Persiste XML/DANFE de uma NF autorizada que NÃO pertence a um {@code CombinedScore} (ex: a NF-e
   * de entrada de anulação). Usa {@code clientName} no lugar do nome resolvido pelo agrupamento,
   * que não existe aqui. Depois de salva, a nota entra na listagem por período e no ZIP de
   * exportação fiscal, como as demais. Idempotente e best-effort (nunca propaga exceção).
   *
   * <p>Sem transação (ver nota de {@link #saveIfAbsent}).
   */
  public void saveAuthorizedNote(String ref, JsonNode rootNode, String clientName) {
    if (store.hasXmlContent(ref)) return;
    try {
      DownloadedNote note = downloadAuthorizedNote(ref, rootNode, clientName); // HTTP
      if (note != null) {
        persist(ref, note); // R2 + banco
      }
    } catch (Exception e) {
      log.warn(
          "[FiscalNoteXmlStorage] Não foi possível salvar a NF ref={}: {}", ref, e.getMessage());
    }
  }

  public byte[] getXmlContent(String ref) {
    return store.getXmlContent(ref);
  }

  /**
   * Retorna o DANFE (PDF) já persistido no R2 para o ref informado, ou {@code null} se ainda não
   * foi salvo — o chamador deve então buscar ao vivo na Focus NFe e salvar via {@link
   * #saveDanfeIfAbsent}.
   */
  public byte[] getDanfeContent(String ref) {
    return store.getDanfeContent(ref);
  }

  /** Agenda o cancelamento (mover para canceladas/) para depois do commit da transação corrente. */
  public void cancelXmlFileAfterCommit(String ref) {
    if (TransactionSynchronizationManager.isSynchronizationActive()) {
      TransactionSynchronizationManager.registerSynchronization(
          new TransactionSynchronization() {
            @Override
            public void afterCommit() {
              cancelXmlFile(ref);
            }
          });
    } else {
      cancelXmlFile(ref);
    }
  }

  public void cancelXmlFile(String ref) {
    store.cancelXmlFile(ref);
  }

  public String getNfNumber(String ref) {
    return store.getNfNumber(ref);
  }
}
