package com.hortifruti.sl.hortifruti.service.billet;

import com.fasterxml.jackson.databind.JsonNode;
import com.hortifruti.sl.hortifruti.exception.billet.BilletException;
import com.hortifruti.sl.hortifruti.integration.sicoob.BilletHttpClient;
import com.hortifruti.sl.hortifruti.model.operation.ExternalOperationType;
import com.hortifruti.sl.hortifruti.model.purchase.CombinedScore;
import com.hortifruti.sl.hortifruti.service.operation.ExternalOperationService;
import com.hortifruti.sl.hortifruti.service.purchase.combinedscore.CombinedScoreService;
import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;

@Slf4j
@Component
@RequiredArgsConstructor
public class BilletCancel {

  private final CombinedScoreService combinedScoreService;
  private final BilletHttpClient httpClient;
  private final BilletConstants billetConstants;
  private final BilletValidation billetValidation;
  private final BilletInfoCombinedAndClient billetInfoCombinedAndClient;
  private final BilletFileStorageService billetFileStorageService;
  private final ExternalOperationService operations;

  /**
   * Baixa o boleto de um agrupamento. Sem transação (já era assim): a operação é registrada ({@code
   * BILLET_CANCEL/STARTED}, chave = nosso número) antes do POST; o desfecho decide o estado:
   *
   * <ul>
   *   <li>204: baixado ⇒ aplica o efeito local (por id do agrupamento) ⇒ {@code SUCCEEDED}; se o
   *       efeito local falhar, o Sicoob JÁ baixou: operação {@code EXTERNAL_CONFIRMED} e a
   *       conciliação repete (idempotente) — o usuário recebe sucesso, não erro.
   *   <li>Qualquer falha (409, 4xx, timeout, 5xx): operação {@code UNKNOWN}; a conciliação consulta
   *       a situação do boleto no Sicoob e decide por fatos (baixado ⇒ aplica local; em aberto ou
   *       liquidado ⇒ {@code FAILED}). O HTTP não é repetido.
   * </ul>
   */
  public BilletCancelResult cancelBillet(Long idCombinedScore) throws IOException, BilletException {
    CombinedScore combinedScore =
        billetInfoCombinedAndClient.findCombinedScoreById(idCombinedScore);
    billetValidation.validateHasBillet(combinedScore);
    return performCancel(combinedScore.getId(), combinedScore.getOurNumberSicoob());
  }

  /**
   * Realiza a baixa (cancelamento) de um boleto diretamente pelo "nosso número" informado pelo
   * operador, sem exigir um {@link CombinedScore} local conhecido — usado no cancelamento
   * manual/avulso (ex: boleto legado, ou cuja referência local foi perdida). Se existir um
   * agrupamento local com esse número, seu status é atualizado; caso contrário a baixa no Sicoob é
   * considerada bem-sucedida mesmo assim.
   */
  public BilletCancelResult cancelBilletByNumber(String nossoNumero) throws BilletException {
    if (nossoNumero == null || nossoNumero.trim().isEmpty()) {
      throw new BilletException("Informe o nosso número do boleto para realizar a baixa.");
    }
    return performCancel(null, nossoNumero.trim());
  }

  private BilletCancelResult performCancel(Long combinedScoreId, String nossoNumero) {
    Long operationId =
        operations.begin(ExternalOperationType.BILLET_CANCEL, combinedScoreId, nossoNumero).getId();
    JsonNode response;
    try {
      response = httpClient.postCancel(buildCancelEndpoint(nossoNumero), buildCancelRequestBody());
    } catch (BilletException e) {
      safely(() -> operations.markUnknown(operationId, e.getMessage()), operationId);
      return handlePostCancelFailure(e);
    } catch (Exception e) {
      safely(() -> operations.markUnknown(operationId, e.getMessage()), operationId);
      throw new BilletException(
          (e instanceof IOException
                  ? "Erro de comunicação ao baixar o boleto: "
                  : "Erro inesperado ao baixar o boleto: ")
              + e.getMessage()
              + ". O resultado no Sicoob é incerto — o sistema consultará o boleto"
              + " automaticamente; confira a situação antes de tentar novamente.");
    }

    if (response != null) {
      // 2xx com corpo: o fluxo atual só devolvia sucesso, sem tocar o local. Não sabemos o que
      // isso significa — deixa a conciliação confirmar a situação real no Sicoob.
      safely(
          () ->
              operations.markExternalConfirmed(
                  operationId, "Sicoob respondeu 2xx com corpo; situação a confirmar"),
          operationId);
      return new BilletCancelResult(
          BilletCancelResult.Outcome.BAIXA_ACEITA_COM_CORPO, "Boleto baixado com sucesso.");
    }

    boolean applied = applyLocalCancellation(combinedScoreId, nossoNumero);
    if (applied) {
      safely(() -> operations.markSucceeded(operationId), operationId);
    } else {
      safely(
          () ->
              operations.markExternalConfirmed(
                  operationId, "Boleto baixado no Sicoob; atualização local incompleta"),
          operationId);
    }
    return new BilletCancelResult(BilletCancelResult.Outcome.BAIXADO, null);
  }

  /**
   * Efeito local de uma baixa confirmada no Sicoob: agrupamento (por id) e arquivo do boleto.
   * Best-effort e idempotente; cada passo na própria transação. Sem {@code combinedScoreId} (baixa
   * avulsa) procura agrupamentos pelo nosso número (que é único). A ausência de correspondência
   * local é esperada na baixa avulsa. Usado também pela conciliação.
   *
   * @return {@code true} se todos os passos aplicáveis foram concluídos
   */
  boolean applyLocalCancellation(Long combinedScoreId, String nossoNumero) {
    try {
      List<Long> ids;
      if (combinedScoreId != null) {
        ids = List.of(combinedScoreId);
      } else {
        ids =
            combinedScoreService.findAllByOurNumberSicoob(nossoNumero).stream()
                .map(CombinedScore::getId)
                .toList();
        if (ids.isEmpty()) {
          log.info(
              "Boleto {} baixado no Sicoob sem CombinedScore local correspondente (baixa"
                  + " avulsa).",
              nossoNumero);
          return true;
        }
      }
      for (Long id : ids) {
        combinedScoreService.registerBilletCancellationById(id);
        billetFileStorageService.cancelBilletFileAfterCommit(id);
      }
      return true;
    } catch (Exception e) {
      log.warn(
          "Boleto {} baixado no Sicoob, mas falhou ao atualizar o registro local correspondente.",
          nossoNumero,
          e);
      return false;
    }
  }

  private void safely(Runnable action, Long operationId) {
    try {
      action.run();
    } catch (Exception e) {
      log.error("Falha ao atualizar a operação externa {}: {}", operationId, e.getMessage(), e);
    }
  }

  private String buildCancelEndpoint(String nossoNumero) {
    return String.format(billetConstants.getBASE_URL() + "boletos/%s/baixar", nossoNumero);
  }

  private Map<String, Object> buildCancelRequestBody() {
    Map<String, Object> requestBody = new HashMap<>();
    requestBody.put("numeroCliente", billetConstants.getClientNumber());
    requestBody.put("codigoModalidade", billetConstants.getMODALITY_CODE());
    return requestBody;
  }

  /**
   * {@link BilletHttpClient} já embrulha qualquer {@link HttpClientErrorException}/{@code
   * HttpServerErrorException} vindo do Sicoob em {@link BilletException} antes que o erro chegue
   * aqui — por isso o corpo da resposta original é inspecionado através de {@code getCause()}, e
   * não capturando o tipo HTTP diretamente (que nunca chegaria cru a este método).
   */
  private BilletCancelResult handlePostCancelFailure(BilletException e) {
    if (e.getCause() instanceof HttpClientErrorException.BadRequest badRequest) {
      String errorBody = badRequest.getResponseBodyAsString();
      if (errorBody.contains("Título em processo de baixa/liquidação")) {
        return new BilletCancelResult(
            BilletCancelResult.Outcome.EM_PROCESSO_DE_BAIXA_OU_LIQUIDACAO,
            "O boleto já está em processo de cancelamento ou já foi liquidado.");
      }
    }
    throw e;
  }
}
