package com.hortifruti.sl.hortifruti.service.invoice;

import com.fasterxml.jackson.databind.JsonNode;
import com.hortifruti.sl.hortifruti.dto.invoice.FiscalNoteXmlExportItem;
import com.hortifruti.sl.hortifruti.dto.invoice.FiscalNoteXmlStorageResponse;
import com.hortifruti.sl.hortifruti.exception.invoice.InvoiceException;
import com.hortifruti.sl.hortifruti.model.FileStatus;
import com.hortifruti.sl.hortifruti.model.invoice.FiscalNoteXmlStorage;
import com.hortifruti.sl.hortifruti.repository.invoice.FiscalNoteAnnulmentRepository;
import com.hortifruti.sl.hortifruti.repository.invoice.FiscalNoteXmlStorageRepository;
import com.hortifruti.sl.hortifruti.repository.purchase.CombinedScoreRepository;
import com.hortifruti.sl.hortifruti.service.storage.R2StorageService;
import com.hortifruti.sl.hortifruti.service.storage.StorageKeyGenerator;
import com.hortifruti.sl.hortifruti.util.BrazilTime;
import com.hortifruti.sl.hortifruti.util.LogSanitizer;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Orquestra a persistência da NF (upload no R2 + linha no banco) e sua leitura. Desfaz o upload no
 * R2 quando perde a corrida de {@code ref} (ver {@link FiscalNoteRefLock}) contra a constraint
 * UNIQUE(ref) do banco, evitando arquivo órfão no bucket.
 */
@Component
@RequiredArgsConstructor
@Slf4j
class FiscalNoteXmlStorageStore {

  private final FiscalNoteXmlStorageRepository repository;
  private final FiscalNoteAnnulmentRepository annulmentRepository;
  private final CombinedScoreRepository combinedScoreRepository;
  private final R2StorageService r2StorageService;
  private final FiscalNoteRefLock refLock;
  private final FiscalNoteFocusNfeClient focusNfeClient;
  private final PlatformTransactionManager transactionManager;

  @Value("${r2.environment}")
  private String environment;

  /**
   * {@code true} só quando já existe XML de verdade salvo pra essa ref (R2 ou, legado, {@code
   * xmlContent}) — diferente de checar só a existência da linha, que também seria {@code true} pra
   * uma linha "fantasma" criada por {@link #saveDanfeIfAbsentLocked} (só DANFE, sem XML, quando
   * alguém abre "Ver NF" antes do polling assíncrono terminar). Usar só a existência da linha pra
   * decidir se ainda falta salvar o XML faria esse salvamento nunca mais acontecer pra essa ref.
   */
  boolean hasXmlContent(String ref) {
    return repository
        .findByRef(ref)
        .map(s -> s.getObjectKey() != null || s.getXmlContent() != null)
        .orElse(false);
  }

  void persistIfAbsent(String ref, String xmlContent, byte[] danfeBytes, NfMetadata metadata) {
    refLock.withLock(ref, () -> persistIfAbsentLocked(ref, xmlContent, danfeBytes, metadata));
  }

  private void persistIfAbsentLocked(
      String ref, String xmlContent, byte[] danfeBytes, NfMetadata metadata) {
    FiscalNoteXmlStorage existing = repository.findByRef(ref).orElse(null);
    if (existing != null && (existing.getObjectKey() != null || existing.getXmlContent() != null)) {
      return;
    }

    String xmlKey = StorageKeyGenerator.generate("notas-fiscais", environment, ref, "xml");
    // Uma linha fantasma (só DANFE, criada por saveDanfeIfAbsentLocked) pode já ter um
    // danfeObjectKey — preserva em vez de subir/perder referência a um segundo PDF.
    String danfeKey = existing != null ? existing.getDanfeObjectKey() : null;
    boolean uploadedDanfeNow = false;
    try {
      r2StorageService.upload(xmlContent.getBytes(), xmlKey, "application/xml");

      if (danfeKey == null && danfeBytes != null && danfeBytes.length > 0) {
        danfeKey = StorageKeyGenerator.generate("notas-fiscais", environment, ref, "pdf");
        r2StorageService.upload(danfeBytes, danfeKey, "application/pdf");
        uploadedDanfeNow = true;
      }

      FiscalNoteXmlStorage storage =
          existing != null ? existing : FiscalNoteXmlStorage.builder().ref(ref).build();
      storage.setNfNumber(metadata.nfNumber());
      storage.setClientName(metadata.clientName());
      storage.setTotalValue(metadata.totalValue());
      storage.setIssuedAt(metadata.issuedAt());
      storage.setObjectKey(xmlKey);
      storage.setDanfeObjectKey(danfeKey);
      if (storage.getCombinedScoreId() == null) {
        // O agrupamento já recebeu o invoice_ref na emissão; anulações não têm agrupamento.
        combinedScoreRepository
            .findByInvoiceRef(ref)
            .ifPresent(combinedScore -> storage.setCombinedScoreId(combinedScore.getId()));
      }

      repository.saveAndFlush(storage);
    } catch (DataIntegrityViolationException e) {
      log.warn(
          "[FiscalNoteXmlStorage] Colisão ao persistir ref={}, removendo upload duplicado: {}",
          ref,
          e.getMessage());
      deleteUploadedQuietly(xmlKey);
      if (uploadedDanfeNow) {
        deleteUploadedQuietly(danfeKey);
      }
    }
  }

  void saveDanfeIfAbsent(String ref, byte[] danfeBytes) {
    if (danfeBytes == null || danfeBytes.length == 0) return;
    refLock.withLock(ref, () -> saveDanfeIfAbsentLocked(ref, danfeBytes));
  }

  private void saveDanfeIfAbsentLocked(String ref, byte[] danfeBytes) {
    FiscalNoteXmlStorage storage = repository.findByRef(ref).orElse(null);
    if (storage != null && storage.getDanfeObjectKey() != null) return;

    String key = null;
    try {
      key = StorageKeyGenerator.generate("notas-fiscais", environment, ref, "pdf");
      r2StorageService.upload(danfeBytes, key, "application/pdf");

      if (storage == null) {
        JsonNode rootNode = focusNfeClient.fetchStatus(ref);
        NfMetadata metadata = focusNfeClient.extractMetadata(rootNode, ref);
        storage =
            FiscalNoteXmlStorage.builder()
                .ref(ref)
                .nfNumber(metadata.nfNumber())
                .clientName(metadata.clientName())
                .totalValue(metadata.totalValue())
                .issuedAt(metadata.issuedAt())
                .danfeObjectKey(key)
                .build();
      } else {
        storage.setDanfeObjectKey(key);
      }
      repository.saveAndFlush(storage);
    } catch (DataIntegrityViolationException e) {
      log.warn(
          "[FiscalNoteXmlStorage] Colisão ao salvar DANFE para ref={}, removendo upload"
              + " duplicado: {}",
          ref,
          e.getMessage());
      deleteUploadedQuietly(key);
    } catch (Exception e) {
      log.warn(
          "[FiscalNoteXmlStorage] Não foi possível salvar DANFE como backup para ref={}: {}",
          ref,
          e.getMessage());
      deleteUploadedQuietly(key);
    }
  }

  /**
   * NFs canceladas (e depois reemitidas sob uma nova {@code ref}) ficam no banco pra histórico, mas
   * não devem contar aqui nem entrar no ZIP de exportação fiscal — só a versão ativa da NF importa
   * pro período.
   */
  List<FiscalNoteXmlStorageResponse> findByPeriod(LocalDate startDate, LocalDate endDate) {
    return repository
        .findByIssuedAtBetweenAndStatusOrderByIssuedAtDesc(startDate, endDate, FileStatus.ACTIVE)
        .stream()
        .map(this::toResponse)
        .toList();
  }

  /**
   * Para a exportação fiscal: todas as NFs emitidas no período, inclusive canceladas e as de
   * anulação — o XML de NF cancelada continua sendo documento fiscal e a contabilidade precisa dele
   * no pacote.
   */
  List<FiscalNoteXmlExportItem> findAllByPeriodForExport(LocalDate startDate, LocalDate endDate) {
    List<FiscalNoteXmlStorage> notes =
        repository.findByIssuedAtBetweenOrderByIssuedAtDesc(startDate, endDate);
    Set<String> annulmentRefs =
        notes.isEmpty()
            ? Set.of()
            : new HashSet<>(
                annulmentRepository.findAnnulmentRefsIn(
                    notes.stream().map(FiscalNoteXmlStorage::getRef).toList()));
    return notes.stream()
        .map(
            s ->
                new FiscalNoteXmlExportItem(
                    s.getRef(),
                    s.getStatus() == FileStatus.CANCELLED,
                    annulmentRefs.contains(s.getRef())))
        .toList();
  }

  byte[] getXmlContent(String ref) {
    FiscalNoteXmlStorage storage =
        repository
            .findByRef(ref)
            .orElseThrow(
                () -> new InvoiceException("XML não encontrado no banco para ref: " + ref));
    if (storage.getObjectKey() != null) {
      return r2StorageService.download(storage.getObjectKey());
    }
    return storage.getXmlContent().getBytes();
  }

  /**
   * Retorna o DANFE (PDF) já persistido no R2 para o ref informado, ou {@code null} se ainda não
   * foi salvo — o chamador deve então buscar ao vivo na Focus NFe e salvar via {@link
   * #saveDanfeIfAbsent}.
   */
  byte[] getDanfeContent(String ref) {
    return repository
        .findByRef(ref)
        .map(FiscalNoteXmlStorage::getDanfeObjectKey)
        .filter(key -> key != null && !key.isBlank())
        .map(r2StorageService::download)
        .orElse(null);
  }

  /**
   * Chamado DEPOIS do commit do cancelamento da NF ({@code cancelXmlFileAfterCommit}). Etapa 2.6:
   * as gravações usam transação PRÓPRIA ({@code REQUIRES_NEW}); um {@code save} comum em {@code
   * afterCommit} participa da transação já commitada e nunca é gravado (comprovado em MySQL real: o
   * XML era movido para {@code canceladas/} no R2 mas a linha seguia {@code ACTIVE}). O R2 segue
   * fora de qualquer transação.
   */
  void cancelXmlFile(String ref) {
    try {
      FiscalNoteXmlStorage storage = repository.findByRef(ref).orElse(null);
      if (storage == null) {
        log.warn(
            "[FiscalNoteXmlStorage] Cancelamento confirmado para ref={}, mas não há registro do"
                + " XML para marcar",
            LogSanitizer.safe(ref));
        return;
      }

      // Marca como cancelada MESMO sem objeto no R2 (XML legado em xml_content): o status é o que
      // diz se a NF é válida; mover o arquivo é só organização.
      if (storage.getObjectKey() != null) {
        storage.setObjectKey(moveToCancelledFolder(storage.getObjectKey()));
      }
      storage.setStatus(FileStatus.CANCELLED);
      storage.setCancelledAt(BrazilTime.now());
      inNewTransaction(() -> repository.save(storage));

      moveDanfeToCancelled(storage);
    } catch (Exception e) {
      log.error(
          "[FiscalNoteXmlStorage] Falha ao mover XML da NF para canceladas (ref={}): {} — requer"
              + " verificação manual no bucket",
          LogSanitizer.safe(ref),
          LogSanitizer.safe(e.getMessage()),
          e);
    }
  }

  /**
   * O DANFE acompanha o XML para {@code canceladas/}. Best-effort e separado do XML: falhar aqui
   * não pode desfazer a marcação de cancelamento já gravada; o DANFE segue referenciado pela chave
   * antiga, que continua válida.
   */
  private void moveDanfeToCancelled(FiscalNoteXmlStorage storage) {
    String danfeKey = storage.getDanfeObjectKey();
    if (danfeKey == null || danfeKey.isBlank()) {
      return;
    }
    try {
      storage.setDanfeObjectKey(moveToCancelledFolder(danfeKey));
      inNewTransaction(() -> repository.save(storage));
    } catch (Exception e) {
      log.error(
          "[FiscalNoteXmlStorage] Falha ao mover DANFE para canceladas (ref={}): {} — requer"
              + " verificação manual no bucket",
          storage.getRef(),
          e.getMessage(),
          e);
    }
  }

  /** Move o objeto para o segmento {@code canceladas/}; se já está lá, devolve a mesma chave. */
  private String moveToCancelledFolder(String key) {
    String destinationKey = StorageKeyGenerator.withCancelledSegment(key, "canceladas");
    if (key.contains("/canceladas/")) {
      return key;
    }
    r2StorageService.moveToCancelled(key, destinationKey);
    return destinationKey;
  }

  String getNfNumber(String ref) {
    return repository.findByRef(ref).map(FiscalNoteXmlStorage::getNfNumber).orElse(ref);
  }

  private void deleteUploadedQuietly(String key) {
    if (key == null) return;
    try {
      r2StorageService.delete(key);
    } catch (Exception e) {
      log.error(
          "[FiscalNoteXmlStorage] Falha ao remover upload órfão key={} após colisão de ref: {}"
              + " — requer limpeza manual no bucket",
          key,
          e.getMessage(),
          e);
    }
  }

  private FiscalNoteXmlStorageResponse toResponse(FiscalNoteXmlStorage s) {
    return new FiscalNoteXmlStorageResponse(
        s.getId(),
        s.getRef(),
        s.getNfNumber(),
        s.getClientName(),
        s.getTotalValue(),
        s.getIssuedAt(),
        s.getCreatedAt());
  }

  private <T> T inNewTransaction(java.util.function.Supplier<T> work) {
    TransactionTemplate template = new TransactionTemplate(transactionManager);
    template.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    return template.execute(status -> work.get());
  }
}
