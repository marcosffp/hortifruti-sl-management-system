package com.hortifruti.sl.hortifruti.service.finance;

import com.hortifruti.sl.hortifruti.dto.bb.BBImportSummary;
import com.hortifruti.sl.hortifruti.dto.sicoob.SicoobImportSummary;
import com.hortifruti.sl.hortifruti.exception.operation.OperationException;
import com.hortifruti.sl.hortifruti.model.AuthenticatedUser;
import com.hortifruti.sl.hortifruti.model.operation.IdempotentOperationType;
import com.hortifruti.sl.hortifruti.service.operation.IdempotentOperationService;
import com.hortifruti.sl.hortifruti.service.operation.IdempotentOperationService.Claim;
import com.hortifruti.sl.hortifruti.util.Fingerprint;
import java.io.IOException;
import java.time.LocalDate;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import tools.jackson.databind.ObjectMapper;

/**
 * Importação de extratos (Sicoob/BB) com idempotência. NÃO é {@code @Transactional}: a consulta ao
 * banco (HTTP externo) acontece fora de transação, entre o claim (T1) e o registro do resultado
 * (T2).
 *
 * <p>A importação já era protegida contra DADOS duplicados por período ({@code alreadyProcessed}: o
 * período buscado antes não chama a API de novo). O que esta camada acrescenta: uma repetição com a
 * mesma chave devolve o resultado ORIGINAL (com os totais, em vez de "já processado, totais
 * zerados"), duas execuções simultâneas da mesma operação são impedidas, e o estado pode ser
 * consultado depois de uma resposta perdida.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class StatementImportOperationService {

  private final StatementService statementService;
  private final IdempotentOperationService operations;

  @org.springframework.beans.factory.annotation.Qualifier("integrationObjectMapper")
  private final ObjectMapper objectMapper;

  @FunctionalInterface
  private interface Importer<T> {
    T run() throws IOException;
  }

  public SicoobImportSummary importFromSicoob(
      String key, AuthenticatedUser user, int mes, int ano, Integer diaInicial, Integer diaFinal)
      throws IOException {
    String ref = "sicoob:" + ano + "-" + mes + ":" + diaInicial + "-" + diaFinal;
    return run(
        key,
        user,
        ref,
        Fingerprint.of("sicoob", mes, ano, diaInicial, diaFinal),
        () -> statementService.importFromSicoobApi(mes, ano, diaInicial, diaFinal),
        SicoobImportSummary.class);
  }

  public BBImportSummary importFromBB(
      String key, AuthenticatedUser user, LocalDate dataInicio, LocalDate dataFim)
      throws IOException {
    String ref = "bb:" + dataInicio + ":" + dataFim;
    return run(
        key,
        user,
        ref,
        Fingerprint.of("bb", dataInicio, dataFim),
        () -> statementService.importFromBBApi(dataInicio, dataFim),
        BBImportSummary.class);
  }

  private <T> T run(
      String key,
      AuthenticatedUser user,
      String ref,
      String hash,
      Importer<T> importer,
      Class<T> type)
      throws IOException {
    Claim claim = operations.claim(key, IdempotentOperationType.STATEMENT_IMPORT, user, ref, hash);
    switch (claim.outcome()) {
      case EXECUTE -> {
        return execute(claim.itemId(), importer);
      }
      case IN_PROGRESS -> throw OperationException.inProgress("PROCESSING");
      case CANCELLED -> throw OperationException.cancelled();
      default -> {
        return replay(claim, type);
      }
    }
  }

  private <T> T execute(Long itemId, Importer<T> importer) throws IOException {
    T summary;
    try {
      summary = importer.run();
    } catch (RuntimeException | IOException e) {
      // A consulta ao banco é de LEITURA e a gravação local é transacional: se a importação lançou,
      // nada foi gravado. Falha confirmada — uma nova tentativa (nova chave) é segura.
      operations.fail(itemId, e.getMessage(), null);
      throw e;
    }
    operations.succeed(itemId, "Importação concluída", toJson(summary));
    return summary;
  }

  private <T> T replay(Claim claim, Class<T> type) {
    switch (claim.status()) {
      case SUCCEEDED -> {
        try {
          return objectMapper.readValue(claim.detailJson(), type);
        } catch (Exception e) {
          throw OperationException.resultUnknown("o resumo registrado não pôde ser lido");
        }
      }
      case FAILED -> throw OperationException.previousFailure(claim.message());
      default -> throw OperationException.resultUnknown(claim.message());
    }
  }

  private String toJson(Object value) {
    try {
      return objectMapper.writeValueAsString(value);
    } catch (Exception e) {
      log.warn("Resumo da importação não serializável; resultado registrado sem detalhe", e);
      return null;
    }
  }
}
