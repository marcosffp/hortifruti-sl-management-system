package com.hortifruti.sl.hortifruti.service.billet;

import com.hortifruti.sl.hortifruti.dto.billet.BilletRequestSimplified;
import com.hortifruti.sl.hortifruti.dto.billet.BilletResponse;
import com.hortifruti.sl.hortifruti.dto.billet.OpenBilletResponse;
import com.hortifruti.sl.hortifruti.dto.billet.Pagador;
import com.hortifruti.sl.hortifruti.exception.billet.BilletException;
import com.hortifruti.sl.hortifruti.exception.purchase.BilletMayExistException;
import com.hortifruti.sl.hortifruti.exception.purchase.CombinedScoreException;
import com.hortifruti.sl.hortifruti.integration.sicoob.SicoobEnvironmentGuard;
import com.hortifruti.sl.hortifruti.model.operation.ExternalOperation;
import com.hortifruti.sl.hortifruti.model.operation.ExternalOperationType;
import com.hortifruti.sl.hortifruti.model.purchase.Client;
import com.hortifruti.sl.hortifruti.model.purchase.CombinedScore;
import com.hortifruti.sl.hortifruti.model.purchase.Status;
import com.hortifruti.sl.hortifruti.service.billet.SicoobOpenBilletReconciler.ReconciledScore;
import com.hortifruti.sl.hortifruti.service.operation.ExternalOperationService;
import com.hortifruti.sl.hortifruti.service.purchase.client.ClientService;
import com.hortifruti.sl.hortifruti.service.purchase.combinedscore.CombinedScoreService;
import java.io.IOException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.client.HttpClientErrorException;

@Slf4j
@Service
@RequiredArgsConstructor
public class BilletService {

  /**
   * Resultado devolvido quando a integração com o Sicoob está desativada (antes: 200 com corpo
   * vazio).
   */
  private static final BilletCancelResult EMPTY_CANCEL_RESULT =
      new BilletCancelResult(BilletCancelResult.Outcome.BAIXA_ACEITA_COM_CORPO, "");

  private final CombinedScoreService combinedScoreService;
  private final ClientService clientService;
  private final BilletFactory billetFactory;
  private final BilletIssue billetIssue;
  private final BilletQuery billetQuery;
  private final BilletCancel billetCancel;
  private final BilletInfoCombinedAndClient billetInfoCombinedAndClient;
  private final BilletFileStorageService billetFileStorageService;
  private final SicoobOpenBilletReconciler sicoobOpenBilletReconciler;
  private final SicoobEnvironmentGuard sicoobEnvironmentGuard;
  private final ExternalOperationService operations;
  private final TransactionTemplate transactionTemplate;

  /**
   * Ação Sicoob a ser executada se o ambiente não estiver bloqueado. Ver {@link #withSicoobGuard}.
   */
  @FunctionalInterface
  private interface SicoobAction<T, E extends Exception> {
    T execute() throws E;
  }

  /**
   * Extrai o guard {@code if (sicoobEnvironmentGuard.isBlocked()) {...}} que se repetia quase
   * idêntico em cada método público que fala com o Sicoob: se o ambiente está bloqueado (sem
   * integração real, ex: dev/test), loga e retorna {@code blockedValue} sem executar {@code
   * action}.
   */
  private <T, E extends Exception> T withSicoobGuard(
      String methodName, T blockedValue, SicoobAction<T, E> action) throws E {
    if (sicoobEnvironmentGuard.isBlocked()) {
      log.info("[Sicoob] {} bloqueado (ambiente sem integração real).", methodName);
      return blockedValue;
    }
    return action.execute();
  }

  public List<CombinedScore> findAllPendingWithBilletByClient(Long clientId) {
    return combinedScoreService.findAllPendingWithBilletByClient(clientId);
  }

  public List<CombinedScore> findAllPendingByClient(Long clientId) {
    return combinedScoreService.findAllPendingByClient(clientId);
  }

  public List<BilletResponse> listBilletByPayer(long clientId) throws IOException {
    return withSicoobGuard(
        "listBilletByPayer", List.of(), () -> billetQuery.listBilletByPayer(clientId));
  }

  public List<BilletResponse> listBilletByPayer(
      long clientId, Integer codigoSituacao, LocalDate dataInicio, LocalDate dataFim)
      throws IOException {
    return withSicoobGuard(
        "listBilletByPayer",
        List.of(),
        () -> billetQuery.listBilletByPayer(clientId, codigoSituacao, dataInicio, dataFim));
  }

  /**
   * Lista todos os boletos em aberto de todos os clientes, ordenados por data de vencimento.
   *
   * <p>Parte dos agrupamentos (CombinedScore) marcados localmente como pendentes/com boleto, mas
   * não confia nesse status local — a conciliação de fato com o Sicoob é feita por {@link
   * SicoobOpenBilletReconciler}.
   *
   * @return Lista de boletos realmente em aberto, ordenada por vencimento (mais próximos primeiro)
   */
  public List<OpenBilletResponse> listAllOpenBillets() {
    return withSicoobGuard(
        "listAllOpenBillets",
        List.of(),
        () -> {
          List<CombinedScore> openScores = combinedScoreService.findAllOpenBillets();
          if (openScores.isEmpty()) {
            return List.of();
          }

          List<ReconciledScore> reconciledScores =
              sicoobOpenBilletReconciler.reconcileOpenScores(openScores);

          List<Long> clientIds =
              reconciledScores.stream().map(rs -> rs.score().getClientId()).distinct().toList();
          Map<Long, String> clientNamesById = clientService.getClientNamesByIds(clientIds);

          return reconciledScores.stream()
              .map(
                  rs -> {
                    CombinedScore cs = rs.score();
                    return new OpenBilletResponse(
                        cs.getId(),
                        cs.getClientId(),
                        clientNamesById.getOrDefault(cs.getClientId(), "Cliente não encontrado"),
                        cs.getTotalValue(),
                        cs.getDueDate(),
                        cs.getYourNumber(),
                        rs.confirmadoNoSicoob());
                  })
              .sorted(
                  Comparator.comparing(
                      OpenBilletResponse::dueDate, Comparator.nullsLast(Comparator.naturalOrder())))
              .toList();
        });
  }

  public BilletPdf issueCopy(Long idCombinedScore) throws IOException {
    return withSicoobGuard(
        "issueCopy", BilletPdf.empty(), () -> billetIssue.issueCopy(idCombinedScore));
  }

  public BilletCancelResult cancelBillet(Long idCombinedScore) throws IOException, BilletException {
    return withSicoobGuard(
        "cancelBillet", EMPTY_CANCEL_RESULT, () -> billetCancel.cancelBillet(idCombinedScore));
  }

  /**
   * Cancelamento manual/avulso de boleto, direto pelo "nosso número" informado pelo operador — sem
   * exigir um agrupamento (CombinedScore) local conhecido.
   */
  public BilletCancelResult cancelBilletByNumber(String nossoNumero) throws BilletException {
    return withSicoobGuard(
        "cancelBilletByNumber",
        EMPTY_CANCEL_RESULT,
        () -> billetCancel.cancelBilletByNumber(nossoNumero));
  }

  public BilletResponse getBilletByCombinedScore(long combinedScoreId) throws IOException {
    return withSicoobGuard(
        "getBilletByCombinedScore",
        new BilletResponse("", "", "", "", "", "", BigDecimal.ZERO, combinedScoreId),
        () -> billetQuery.getBilletByCombinedScore(combinedScoreId));
  }

  /**
   * Baixa o PDF do boleto exatamente como foi gerado e guardado no R2, sem emitir uma via nova no
   * Sicoob (diferente de {@link #issueCopy}).
   */
  public BilletPdf getStoredBilletFile(Long combinedScoreId) {
    CombinedScore combinedScore =
        billetInfoCombinedAndClient.findCombinedScoreById(combinedScoreId);
    byte[] pdfBytes = billetFileStorageService.getBilletFileContent(combinedScoreId);
    return buildPdfResponse(pdfBytes, combinedScore.getYourNumber());
  }

  /**
   * Marca manualmente como pago um agrupamento com boleto (ex: pagamento recebido por fora do
   * Sicoob). Diferente de {@link CombinedScoreService#confirmPayment}, que é para agrupamentos sem
   * boleto, este método é justamente para os que têm boleto — por isso não bloqueia por hasBillet,
   * apenas exige que exista um boleto associado.
   */
  @Transactional
  public void markBilletAsPaid(Long combinedScoreId) {
    CombinedScore combinedScore =
        billetInfoCombinedAndClient.findCombinedScoreById(combinedScoreId);

    if (!combinedScore.isHasBillet()) {
      throw new CombinedScoreException("Agrupamento não possui boleto associado.");
    }

    if (combinedScore.getStatus() == Status.PAGO) {
      throw new CombinedScoreException("O pagamento deste agrupamento já foi confirmado.");
    }

    combinedScoreService.updateStatus(combinedScoreId, Status.PAGO);
  }

  /**
   * Gera um boleto para um CombinedScore específico e retorna o PDF para download.
   *
   * <p>Três momentos — a chamada HTTP ao Sicoob NÃO roda dentro de transação:
   *
   * <ol>
   *   <li><b>T1 (curta):</b> trava o agrupamento (FOR UPDATE), checa duplicidade (boleto já gerado
   *       ou emissão em andamento), monta o pedido e registra a operação ({@code
   *       BILLET_ISSUE/STARTED}) com o {@code seuNumero}. Commit — o lock é liberado antes do HTTP.
   *   <li><b>HTTP:</b> POST no Sicoob. Em qualquer falha, consulta o Sicoob pelo {@code seuNumero}
   *       antes de concluir que o boleto não foi criado. Nunca repete o POST.
   *   <li><b>T2 (curta):</b> trava de novo, registra o boleto no agrupamento (e o vencimento
   *       escolhido) e fecha a operação. Se T2 falhar, a operação fica {@code EXTERNAL_CONFIRMED} e
   *       a conciliação conclui o registro.
   * </ol>
   *
   * O armazenamento do PDF no R2 acontece depois, fora de qualquer transação: sua falha não pode
   * marcar nada como rollback-only (AUD-002).
   *
   * @param combinedScoreId ID do CombinedScore
   * @param number Número identificador do boleto
   * @param dueDate Data de vencimento opcional como String (formato yyyy-MM-dd) - se null, usa a
   *     data padrão do CombinedScore
   * @return Resposta HTTP contendo o PDF do boleto gerado
   * @throws IOException Se houver erro na comunicação ou no processamento da resposta
   */
  public BilletPdf generateBillet(Long combinedScoreId, String number, String dueDate)
      throws IOException {
    return withSicoobGuard(
        "generateBillet",
        BilletPdf.empty(),
        () -> {
          PreparedBillet prepared =
              transactionTemplate.execute(
                  status -> prepareBillet(combinedScoreId, number, dueDate));
          Long operationId = prepared.operationId();

          Map<String, Object> responseBody;
          try {
            responseBody = issueBilletAndExtractResponse(prepared.request());
          } catch (Exception issueError) {
            // Não sabemos se o Sicoob processou a requisição antes da falha (ex: timeout esperando
            // a resposta) — como o "seuNumero" (number) é definido por nós e já está persistido,
            // sempre podemos consultá-lo depois: se o Sicoob já o reconhece, o boleto de fato foi
            // criado e só a resposta se perdeu. Sem essa checagem, o usuário veria erro e
            // tentaria de novo, duplicando o boleto.
            ReconciledBillet reconciled =
                tryReconcileAfterIssueFailure(prepared.clientId(), number, issueError);
            if (reconciled.responseBody() == null) {
              closeOperationAfterUnconfirmedFailure(operationId, issueError, reconciled);
              boolean definitelyNotCreated =
                  isRejectedBySicoob(issueError) && reconciled.lookupSucceeded();
              String message =
                  "Erro ao gerar o boleto: "
                      + issueError.getMessage()
                      + (definitelyNotCreated
                          ? ""
                          : ". O resultado no Sicoob é incerto: uma nova emissão para este"
                              + " agrupamento ficará bloqueada até a conciliação automática"
                              + " confirmar o desfecho.");
              throw definitelyNotCreated
                  ? new CombinedScoreException(message, issueError)
                  : new BilletMayExistException(message, issueError);
            }
            responseBody = reconciled.responseBody();
          }

          byte[] pdfBytes = (byte[]) responseBody.get("pdf");

          // A partir daqui o Sicoob já confirmou que criou o boleto — qualquer falha abaixo é só
          // no registro/pós-processamento local, NÃO significa que o boleto não foi emitido. Por
          // isso essas falhas não são mais reembrulhadas como "erro ao gerar o boleto" (o que
          // sugeriria ao usuário que é seguro tentar de novo e arriscaria duplicar no Sicoob).
          String nossoNumero = (String) responseBody.get("nossoNumero");
          String seuNumero = (String) responseBody.get("seuNumero");
          try {
            registerIssuedBillet(
                combinedScoreId, nossoNumero, seuNumero, prepared.customDueDate(), operationId);
          } catch (Exception persistError) {
            safelyMark(
                operationId,
                () ->
                    operations.markExternalConfirmed(
                        operationId, "Boleto emitido no Sicoob; falha ao registrar localmente"),
                "falha no registro local");
            log.error(
                "CRÍTICO: boleto emitido no Sicoob (nossoNumero={}) mas falha ao registrar"
                    + " localmente para combinedScoreId={} — a conciliação automática tentará"
                    + " concluir o registro",
                nossoNumero,
                combinedScoreId,
                persistError);
            throw new BilletMayExistException(
                "O boleto FOI emitido com sucesso no Sicoob (nosso número="
                    + nossoNumero
                    + "), mas houve uma falha ao registrar isso no sistema. NÃO gere outro boleto"
                    + " para este agrupamento — o sistema tentará concluir o registro"
                    + " automaticamente; se persistir, contate o suporte informando este número.",
                persistError);
          }

          try {
            if (pdfBytes != null && pdfBytes.length > 0) {
              billetFileStorageService.saveBilletFile(combinedScoreId, pdfBytes);
            }
          } catch (Exception storageError) {
            log.warn(
                "Falha ao armazenar o PDF do boleto (combinedScoreId={}) — não afeta a emissão,"
                    + " que já foi confirmada e registrada; o PDF pode ser obtido depois via 2ª"
                    + " via",
                combinedScoreId,
                storageError);
          }

          return buildPdfResponse(pdfBytes, seuNumero);
        });
  }

  private record PreparedBillet(
      BilletRequestSimplified request, long clientId, LocalDate customDueDate, Long operationId) {}

  /** T1: leituras + registro da operação; nenhuma chamada externa. */
  private PreparedBillet prepareBillet(Long combinedScoreId, String number, String dueDate) {
    // Trava a linha do agrupamento (SELECT ... FOR UPDATE) para serializar requisições
    // concorrentes: a segunda só prossegue depois que a primeira commitou a operação em andamento
    // (T1) e cai no bloqueio de duplicidade abaixo.
    CombinedScore combinedScore = combinedScoreService.findByIdForUpdate(combinedScoreId);

    if (combinedScore.isHasBillet()) {
      throw new CombinedScoreException(
          "Boleto já foi gerado para este agrupamento (id " + combinedScoreId + ").");
    }

    operations
        .findOpen(combinedScoreId, ExternalOperationType.BILLET_ISSUE)
        .ifPresent(
            open -> {
              throw new CombinedScoreException(
                  "Já existe uma emissão de boleto em andamento (ou aguardando conciliação) para"
                      + " este agrupamento (id "
                      + combinedScoreId
                      + ", seu número "
                      + open.getExternalRef()
                      + "). Aguarde a conclusão antes de tentar novamente.");
            });

    BilletRequestSimplified request;
    LocalDate customDueDate = null;
    try {
      Client client = billetInfoCombinedAndClient.findClientById(combinedScore.getClientId());
      Pagador pagador = billetFactory.createPagadorFromClient(client);

      if (dueDate != null && !dueDate.trim().isEmpty()) {
        LocalDate parsed = LocalDate.parse(dueDate);
        if (!parsed.equals(combinedScore.getDueDate())) {
          customDueDate = parsed;
        }
      }

      request = billetFactory.createBilletRequest(combinedScore, combinedScoreId, pagador, number);
      if (customDueDate != null) {
        // O vencimento escolhido só é gravado no agrupamento em T2, junto com o boleto — antes,
        // era gravado e revertido por rollback se a emissão falhasse. Aqui a entidade está
        // gerenciada: alterá-la agora seria gravado no commit de T1.
        request =
            new BilletRequestSimplified(
                request.dataEmissao(),
                request.seuNumero(),
                request.valor(),
                customDueDate.toString(),
                request.pagador());
      }
    } catch (Exception buildError) {
      // Nada foi enviado nem registrado: não há o que reconciliar.
      throw new CombinedScoreException(
          "Erro ao gerar o boleto: " + buildError.getMessage(), buildError);
    }

    ExternalOperation operation =
        operations.begin(ExternalOperationType.BILLET_ISSUE, combinedScoreId, number);
    return new PreparedBillet(
        request, combinedScore.getClientId(), customDueDate, operation.getId());
  }

  /**
   * T2 (também usada pela conciliação): registra o boleto no agrupamento e fecha a operação, na
   * mesma transação. Idempotente — se o agrupamento já tem este nosso número, só fecha a operação.
   */
  void registerIssuedBillet(
      Long combinedScoreId,
      String nossoNumero,
      String seuNumero,
      LocalDate customDueDate,
      Long operationId) {
    transactionTemplate.executeWithoutResult(
        status -> {
          CombinedScore combinedScore = combinedScoreService.findByIdForUpdate(combinedScoreId);
          if (combinedScore.isHasBillet()) {
            if (!nossoNumero.equals(combinedScore.getOurNumberSicoob())) {
              throw new CombinedScoreException(
                  "Agrupamento "
                      + combinedScoreId
                      + " já possui outro boleto (nosso número "
                      + combinedScore.getOurNumberSicoob()
                      + "); o nosso número emitido "
                      + nossoNumero
                      + " exige conferência manual.");
            }
          } else {
            if (customDueDate != null) {
              combinedScore.setDueDate(customDueDate);
            }
            combinedScore.registrarBoleto(nossoNumero, seuNumero);
            combinedScoreService.save(combinedScore);
          }
          operations.markSucceeded(operationId);
        });
  }

  /** Resultado da conciliação: corpo reconstruído (se o Sicoob confirmou) e se a consulta rodou. */
  private record ReconciledBillet(Map<String, Object> responseBody, boolean lookupSucceeded) {}

  /**
   * Consulta o Sicoob pelo "seuNumero" (gerado por nós antes da emissão, então sempre disponível)
   * para confirmar se a emissão que falhou no cliente na verdade foi processada do outro lado.
   */
  private ReconciledBillet tryReconcileAfterIssueFailure(
      long clientId, String seuNumero, Exception issueError) {
    BilletResponse reconciled;
    try {
      reconciled = billetQuery.findBySeuNumero(clientId, seuNumero);
    } catch (Exception lookupError) {
      log.warn(
          "Não foi possível consultar o Sicoob para reconciliar o boleto seuNumero={} após falha"
              + " na emissão — reportando a falha original: {}",
          seuNumero,
          lookupError.getMessage());
      return new ReconciledBillet(null, false);
    }
    if (reconciled == null) {
      return new ReconciledBillet(null, true);
    }
    log.warn(
        "Emissão de boleto (seuNumero={}) falhou no cliente ({}), mas reconciliação confirmou"
            + " que o Sicoob já processou a requisição (nossoNumero={}) — tratando como emitido"
            + " para evitar duplicidade",
        seuNumero,
        issueError.getMessage(),
        reconciled.nossoNumero());

    Map<String, Object> responseBody = new HashMap<>();
    responseBody.put("nossoNumero", reconciled.nossoNumero());
    responseBody.put("seuNumero", reconciled.seuNumero());
    try {
      responseBody.put("pdf", billetIssue.issueCopyByOurNumber(reconciled.nossoNumero()).content());
    } catch (Exception pdfError) {
      // O boleto existe e DEVE ser registrado; só o PDF não veio. Sem o PDF o usuário recebe erro
      // depois do registro (ver generateBillet) e pode baixar a 2ª via.
      log.warn(
          "Boleto seuNumero={} confirmado no Sicoob, mas a 2ª via falhou: {}",
          seuNumero,
          pdfError.getMessage());
      responseBody.put("pdf", new byte[0]);
    }
    return new ReconciledBillet(responseBody, true);
  }

  /** O Sicoob respondeu 4xx ao POST: o pedido foi recusado, não criado. */
  private boolean isRejectedBySicoob(Throwable error) {
    for (Throwable cause = error; cause != null; cause = cause.getCause()) {
      if (cause instanceof HttpClientErrorException) {
        return true;
      }
      if (cause.getCause() == cause) {
        break;
      }
    }
    return false;
  }

  private void closeOperationAfterUnconfirmedFailure(
      Long operationId, Exception issueError, ReconciledBillet reconciled) {
    String reason = "Falha na emissão: " + issueError.getMessage();
    if (isRejectedBySicoob(issueError) && reconciled.lookupSucceeded()) {
      safelyMark(operationId, () -> operations.markFailed(operationId, reason), "recusa do Sicoob");
    } else {
      // Timeout/5xx/erro de leitura: o Sicoob pode ter criado o boleto e a consulta de agora pode
      // não enxergá-lo ainda. Só a conciliação periódica pode liberar uma nova emissão.
      safelyMark(
          operationId, () -> operations.markUnknown(operationId, reason), "desfecho incerto");
    }
  }

  /** Atualizar a operação é auditoria/recuperação: nunca pode mascarar o erro original. */
  private void safelyMark(Long operationId, Runnable mark, String what) {
    try {
      mark.run();
    } catch (Exception e) {
      log.error(
          "Falha ao registrar na operação externa {} o desfecho '{}': {}",
          operationId,
          what,
          e.getMessage(),
          e);
    }
  }

  private Map<String, Object> issueBilletAndExtractResponse(BilletRequestSimplified billetRequest)
      throws IOException {
    Map<String, Object> responseBody = billetIssue.issueBillet(billetRequest);

    if (responseBody == null) {
      throw new CombinedScoreException("Erro ao processar a resposta da API: corpo vazio.");
    }

    return responseBody;
  }

  private BilletPdf buildPdfResponse(byte[] pdfBytes, String yourNumber) {
    return new BilletPdf(pdfBytes, "BOL-" + yourNumber + ".pdf");
  }
}
