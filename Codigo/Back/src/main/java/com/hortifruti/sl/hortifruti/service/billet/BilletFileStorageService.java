package com.hortifruti.sl.hortifruti.service.billet;

import com.hortifruti.sl.hortifruti.exception.storage.StorageNotFoundException;
import com.hortifruti.sl.hortifruti.model.FileStatus;
import com.hortifruti.sl.hortifruti.model.billet.BilletFile;
import com.hortifruti.sl.hortifruti.repository.billet.BilletFileRepository;
import com.hortifruti.sl.hortifruti.service.storage.R2StorageService;
import com.hortifruti.sl.hortifruti.service.storage.StorageKeyGenerator;
import com.hortifruti.sl.hortifruti.util.BrazilTime;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

@Slf4j
@Service
@RequiredArgsConstructor
public class BilletFileStorageService {

  private final R2StorageService r2StorageService;
  private final BilletFileRepository billetFileRepository;
  private final PlatformTransactionManager transactionManager;

  @Value("${r2.environment}")
  private String environment;

  /**
   * Envia o PDF do boleto para o R2 e registra a chave. Idempotente: se já existe um arquivo ATIVO
   * para este combinedScoreId (reprocessamento/retry), reaproveita em vez de duplicar. Lança
   * StorageException se o upload falhar — a geração do boleto não deve ser considerada concluída.
   *
   * <p>Deliberadamente SEM {@code @Transactional} (Etapa 2.6): o upload ao R2 não pode segurar uma
   * conexão/transação do banco. A ordem é a de sempre — objeto primeiro, linha depois (se o save
   * falhar sobra um objeto órfão inofensivo; uma nova tentativa reaproveita/recria) — e o único
   * write ({@code save}) tem a transação do próprio repository.
   */
  public BilletFile saveBilletFile(Long combinedScoreId, byte[] pdfBytes) {
    var existing =
        billetFileRepository.findByCombinedScoreIdAndStatus(combinedScoreId, FileStatus.ACTIVE);
    if (existing.isPresent()) {
      log.info(
          "[BilletFileStorage] combinedScoreId={} já possui arquivo ativo (key={}),"
              + " reaproveitando — reprocessamento/retry detectado",
          combinedScoreId,
          existing.get().getObjectKey());
      return existing.get();
    }

    String key =
        StorageKeyGenerator.generate(
            "boletos", environment, String.valueOf(combinedScoreId), "pdf");
    r2StorageService.upload(pdfBytes, key, "application/pdf");

    BilletFile billetFile =
        BilletFile.builder().combinedScoreId(combinedScoreId).objectKey(key).build();
    return billetFileRepository.save(billetFile);
  }

  /**
   * Baixa do R2 o PDF do boleto ativo associado ao combinedScoreId. Lança StorageNotFoundException
   * (404) se não houver arquivo ativo (ex: boleto cancelado, ou gerado antes desta funcionalidade
   * existir) — condição esperada do domínio, não uma falha de infraestrutura.
   */
  public byte[] getBilletFileContent(Long combinedScoreId) {
    BilletFile billetFile =
        billetFileRepository
            .findByCombinedScoreIdAndStatus(combinedScoreId, FileStatus.ACTIVE)
            .orElseThrow(
                () ->
                    new StorageNotFoundException(
                        "Nenhum boleto armazenado foi encontrado para este registro. Tente"
                            + " emitir uma 2ª via."));
    return r2StorageService.download(billetFile.getObjectKey());
  }

  /**
   * Agenda a movimentação do arquivo do boleto para a pasta de cancelados, para ser executada
   * somente após o commit da transação corrente (garante que o cancelamento já está confirmado no
   * banco antes de tocar no R2 — ver plano de implementação).
   */
  public void cancelBilletFileAfterCommit(Long combinedScoreId) {
    if (TransactionSynchronizationManager.isSynchronizationActive()) {
      TransactionSynchronizationManager.registerSynchronization(
          new TransactionSynchronization() {
            @Override
            public void afterCommit() {
              cancelBilletFile(combinedScoreId);
            }
          });
    } else {
      cancelBilletFile(combinedScoreId);
    }
  }

  /**
   * Move o arquivo do boleto para "cancelados" no R2 e registra o novo estado. Chamado DEPOIS do
   * commit do cancelamento (ver {@link #cancelBilletFileAfterCommit}).
   *
   * <p>Etapa 2.6 — duas correções comprovadas em MySQL real: (1) o {@code @Transactional} antigo
   * era inócuo (auto-invocação) e, pior, o {@code save} dentro de {@code afterCommit} participava
   * da transação JÁ COMMITADA do chamador, então o novo estado nunca era gravado: o objeto ia para
   * "cancelados" no R2 mas a linha seguia {@code ACTIVE} apontando para a chave antiga; (2) o R2
   * rodava dentro de transação. Agora o R2 roda sem transação e só a atualização da linha usa uma
   * transação PRÓPRIA ({@code REQUIRES_NEW}).
   */
  public void cancelBilletFile(Long combinedScoreId) {
    try {
      var activeFile =
          billetFileRepository.findByCombinedScoreIdAndStatus(combinedScoreId, FileStatus.ACTIVE);
      if (activeFile.isEmpty()) {
        log.warn(
            "[BilletFileStorage] Cancelamento confirmado para combinedScoreId={}, mas nenhum"
                + " arquivo ativo encontrado no R2 para mover",
            combinedScoreId);
        return;
      }

      BilletFile billetFile = activeFile.get();
      String destinationKey =
          StorageKeyGenerator.withCancelledSegment(billetFile.getObjectKey(), "cancelados");
      r2StorageService.moveToCancelled(billetFile.getObjectKey(), destinationKey);

      billetFile.setObjectKey(destinationKey);
      billetFile.setStatus(FileStatus.CANCELLED);
      billetFile.setCancelledAt(BrazilTime.now());
      newTransaction().executeWithoutResult(status -> billetFileRepository.save(billetFile));
    } catch (Exception e) {
      log.error(
          "[BilletFileStorage] Falha ao mover arquivo do boleto para cancelados"
              + " (combinedScoreId={}): {} — requer verificação manual no bucket",
          combinedScoreId,
          e.getMessage(),
          e);
    }
  }

  private TransactionTemplate newTransaction() {
    TransactionTemplate template = new TransactionTemplate(transactionManager);
    template.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    return template;
  }

  /**
   * Indica se o agrupamento já teve algum arquivo de boleto, ativo ou cancelado. Usado pelo
   * cancelamento de agrupamento como um dos sinais de "já teve documento".
   */
  public boolean hasAnyFile(Long combinedScoreId) {
    return billetFileRepository.existsByCombinedScoreId(combinedScoreId);
  }

  /**
   * Remove (objeto no R2 e linha no banco) todos os arquivos de boleto do agrupamento, ativos ou
   * cancelados. Não abre transação própria: participa da transação do chamador (a exclusão local do
   * agrupamento), para que as linhas saiam junto com ele. Uma falha do R2 não aborta a exclusão —
   * um objeto órfão no bucket, que requer limpeza manual, é bem menos grave que travar o
   * cancelamento do agrupamento por uma falha transitória de armazenamento.
   */
  public void deleteAllFiles(Long combinedScoreId) {
    List<BilletFile> files = billetFileRepository.findByCombinedScoreId(combinedScoreId);
    for (BilletFile file : files) {
      deleteR2Quietly(file.getObjectKey());
    }
    billetFileRepository.deleteAll(files);
  }

  private void deleteR2Quietly(String key) {
    if (key == null || key.isBlank()) {
      return;
    }
    try {
      r2StorageService.delete(key);
    } catch (Exception e) {
      log.error(
          "[CombinedScoreCancellation] Falha ao remover arquivo do R2 (key={}) — requer limpeza"
              + " manual no bucket",
          key,
          e);
    }
  }
}
