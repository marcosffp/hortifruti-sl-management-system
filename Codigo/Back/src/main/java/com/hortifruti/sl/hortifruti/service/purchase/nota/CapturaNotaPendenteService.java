package com.hortifruti.sl.hortifruti.service.purchase.nota;

import com.hortifruti.sl.hortifruti.dto.purchase.ManualPurchaseRequest;
import com.hortifruti.sl.hortifruti.dto.purchase.PurchaseResponse;
import com.hortifruti.sl.hortifruti.dto.purchase.nota.CapturaIniciadaResponse;
import com.hortifruti.sl.hortifruti.dto.purchase.nota.CapturaPendenteResponse;
import com.hortifruti.sl.hortifruti.dto.purchase.nota.NotaExtracaoResponse;
import com.hortifruti.sl.hortifruti.exception.purchase.CapturaNotaPendenteNaoEncontradaException;
import com.hortifruti.sl.hortifruti.exception.purchase.PurchaseException;
import com.hortifruti.sl.hortifruti.mapper.purchase.PurchaseMapper;
import com.hortifruti.sl.hortifruti.model.purchase.CapturaNotaPendente;
import com.hortifruti.sl.hortifruti.model.purchase.Purchase;
import com.hortifruti.sl.hortifruti.model.purchase.StatusCaptura;
import com.hortifruti.sl.hortifruti.repository.purchase.CapturaNotaPendenteRepository;
import com.hortifruti.sl.hortifruti.repository.purchase.PurchaseRepository;
import com.hortifruti.sl.hortifruti.service.purchase.PurchaseService;
import com.hortifruti.sl.hortifruti.service.storage.R2StorageService;
import com.hortifruti.sl.hortifruti.service.storage.StorageKeyGenerator;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.multipart.MultipartFile;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

/**
 * Recebe a foto de uma nota (de um dispositivo vinculado ou do próprio usuário autenticado, pra
 * teste sem celular), guarda no R2 e dispara a extração em segundo plano — ver {@link
 * CapturaExtracaoAsyncService}. A resposta ao chamador é imediata (a captura fica {@code
 * RECEBIDA}/{@code EXTRAINDO}); o PC descobre quando a extração termina consultando {@link
 * #listarPendentes} (ver Etapa 5 da spec, notificação em tempo real via SSE).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CapturaNotaPendenteService {

  private static final List<StatusCaptura> STATUS_PENDENTES =
      List.of(
          StatusCaptura.RECEBIDA,
          StatusCaptura.EXTRAINDO,
          StatusCaptura.PRONTA,
          StatusCaptura.ERRO);

  private final CapturaNotaPendenteRepository capturaNotaPendenteRepository;
  private final NotaUploadService notaUploadService;
  private final R2StorageService r2StorageService;
  private final CapturaExtracaoAsyncService capturaExtracaoAsyncService;

  @org.springframework.beans.factory.annotation.Qualifier("integrationObjectMapper")
  private final ObjectMapper objectMapper;

  private final PurchaseService purchaseService;
  private final PurchaseRepository purchaseRepository;
  private final PurchaseMapper purchaseMapper;

  @Value("${r2.environment}")
  private String environment;

  public CapturaIniciadaResponse receberCaptura(
      MultipartFile file, Long usuarioId, Long dispositivoId) {
    NotaUploadService.ValidatedFile validated = notaUploadService.validate(file);

    String extensao = MediaType.IMAGE_PNG_VALUE.equals(validated.contentType()) ? "png" : "jpg";
    String r2Key =
        StorageKeyGenerator.generate(
            "notas-pendentes", environment, UUID.randomUUID().toString(), extensao);
    r2StorageService.upload(validated.bytes(), r2Key, validated.contentType());

    CapturaNotaPendente captura =
        CapturaNotaPendente.builder()
            .usuarioId(usuarioId)
            .dispositivoId(dispositivoId)
            .r2Key(r2Key)
            .contentType(validated.contentType())
            .status(StatusCaptura.RECEBIDA)
            .build();
    capturaNotaPendenteRepository.save(captura);

    log.info(
        "Captura de nota recebida: capturaId={}, usuarioId={}, dispositivoId={}",
        captura.getId(),
        usuarioId,
        dispositivoId);
    capturaExtracaoAsyncService.processar(captura.getId());

    return new CapturaIniciadaResponse(captura.getId());
  }

  public List<CapturaPendenteResponse> listarPendentes(Long usuarioId) {
    return capturaNotaPendenteRepository
        .findByUsuarioIdAndStatusInOrderByCriadaEmDesc(usuarioId, STATUS_PENDENTES)
        .stream()
        .map(this::toResponse)
        .toList();
  }

  /**
   * Transforma uma captura revisada numa compra real, reaproveitando {@link
   * PurchaseService#createManualPurchase} (mesma criação usada pelo lançamento manual — os itens já
   * vêm editados/conferidos pela tela de revisão). O destino da foto depende só do cliente
   * escolhido: se ele exige comprovante ({@code Client#requiresPurchaseProof}), a chave R2 da
   * captura é anexada à compra; senão, a foto é descartada do R2 (só os dados extraídos ficam) —
   * MAS só quando nenhuma outra captura ainda usa essa mesma foto (ver {@link
   * #podeApagarFotoDoR2}): uma foto com várias notas gera várias {@code CapturaNotaPendente} com o
   * mesmo {@code r2Key} (ver {@code CapturaExtracaoAsyncService}), e apagar cedo demais quebraria a
   * revisão/comprovante de uma nota-irmã ainda não finalizada.
   */
  @Transactional
  public PurchaseResponse confirmarComoCompra(
      Long capturaId, Long usuarioId, ManualPurchaseRequest request) {
    CapturaNotaPendente captura =
        capturaNotaPendenteRepository
            .findByIdAndUsuarioId(capturaId, usuarioId)
            .orElseThrow(
                () -> new CapturaNotaPendenteNaoEncontradaException("Captura não encontrada."));

    Purchase purchase = purchaseService.createManualPurchase(request);

    if (purchase.getClient().isRequiresPurchaseProof()) {
      purchase.setImagemR2Key(captura.getR2Key());
      purchaseRepository.save(purchase);
    } else if (podeApagarFotoDoR2(captura.getId(), captura.getR2Key())) {
      apagarFotoDoR2AposCommit(captura.getId(), captura.getR2Key());
    }

    captura.setStatus(StatusCaptura.CONFIRMADA);
    capturaNotaPendenteRepository.save(captura);

    return purchaseMapper.toResponse(purchase);
  }

  /**
   * Conservador de propósito: numa corrida entre confirmações simultâneas de notas-irmãs (mesma
   * foto), o pior caso é a foto ficar órfã no R2 em vez de ser apagada antes da hora.
   */
  private boolean podeApagarFotoDoR2(Long capturaId, String r2Key) {
    boolean irmaAindaPendente =
        capturaNotaPendenteRepository.findByR2Key(r2Key).stream()
            .anyMatch(
                outra ->
                    !outra.getId().equals(capturaId)
                        && outra.getStatus() != StatusCaptura.CONFIRMADA
                        && outra.getStatus() != StatusCaptura.DESCARTADA);
    if (irmaAindaPendente) {
      return false;
    }
    return !purchaseRepository.existsByImagemR2Key(r2Key);
  }

  /**
   * A exclusão da foto roda DEPOIS do commit (Etapa 2.6), nunca dentro da transação:
   *
   * <ul>
   *   <li>antes, o delete ocorria antes do commit — se o commit falhasse, a foto já estava apagada
   *       mas a captura seguia pendente (perda do arquivo necessário para repetir a confirmação);
   *       se o R2 estivesse fora, a confirmação da compra inteira era desfeita;
   *   <li>agora a confirmação não depende da disponibilidade do R2; a falha do delete deixa, no
   *       pior caso, uma foto órfã registrada em log com a chave (mesma convenção de {@code
   *       BilletFileStorageService#deleteAllFiles}) — o delete é idempotente e pode ser repetido
   *       manualmente;
   *   <li>a decisão é REVALIDADA no momento do delete (nenhuma irmã pendente nem compra
   *       referenciando a chave), para nunca apagar uma foto que passou a ser referenciada.
   * </ul>
   */
  private void apagarFotoDoR2AposCommit(Long capturaId, String r2Key) {
    if (TransactionSynchronizationManager.isSynchronizationActive()) {
      TransactionSynchronizationManager.registerSynchronization(
          new TransactionSynchronization() {
            @Override
            public void afterCommit() {
              apagarFotoDoR2SeAindaSemReferencia(capturaId, r2Key);
            }
          });
    } else {
      apagarFotoDoR2SeAindaSemReferencia(capturaId, r2Key);
    }
  }

  private void apagarFotoDoR2SeAindaSemReferencia(Long capturaId, String r2Key) {
    try {
      if (podeApagarFotoDoR2(capturaId, r2Key)) {
        r2StorageService.delete(r2Key);
      }
    } catch (Exception e) {
      log.error(
          "[CapturaNotaPendente] Compra confirmada, mas a foto não pôde ser removida do R2"
              + " (capturaId={}, key={}) — requer limpeza manual no bucket",
          capturaId,
          r2Key,
          e);
    }
  }

  @Transactional
  public void descartar(Long capturaId, Long usuarioId) {
    CapturaNotaPendente captura =
        capturaNotaPendenteRepository
            .findByIdAndUsuarioId(capturaId, usuarioId)
            .orElseThrow(
                () -> new CapturaNotaPendenteNaoEncontradaException("Captura não encontrada."));

    captura.setStatus(StatusCaptura.DESCARTADA);
    capturaNotaPendenteRepository.save(captura);
  }

  /**
   * Repete a extração de uma captura que falhou, reaproveitando a foto já salva no R2 (ver {@link
   * #receberCaptura}) — evita que o usuário tenha que tirar/enviar a foto de novo só porque a IA
   * estava sobrecarregada ou instável na 1ª tentativa. Também aceita {@code PRONTA}, a pedido
   * explícito do usuário (a leitura perdeu itens da nota): nesse caso refaz com prompt reforçado e
   * só substitui a extração se a nova leitura der certo. {@code CONFIRMADA}/{@code DESCARTADA}
   * nunca são reprocessadas — sobrescreveriam algo que o usuário já decidiu.
   */
  public void reprocessar(Long capturaId, Long usuarioId) {
    CapturaNotaPendente captura =
        capturaNotaPendenteRepository
            .findByIdAndUsuarioId(capturaId, usuarioId)
            .orElseThrow(
                () -> new CapturaNotaPendenteNaoEncontradaException("Captura não encontrada."));

    if (captura.getStatus() == StatusCaptura.PRONTA) {
      capturaExtracaoAsyncService.reprocessarAtento(capturaId);
      return;
    }
    if (captura.getStatus() != StatusCaptura.ERRO) {
      throw new PurchaseException(
          "Só é possível reprocessar uma captura pronta pra revisar ou com erro na extração.");
    }

    capturaExtracaoAsyncService.processar(capturaId);
  }

  /**
   * A tela de revisão compara a extração lado a lado com a foto original — sem isso, o PC não tem
   * como mostrar a imagem de uma captura recebida de outro dispositivo (só quem fotografou viu a
   * foto até baixar isso de volta do R2).
   */
  public ImagemCaptura buscarImagem(Long capturaId, Long usuarioId) {
    CapturaNotaPendente captura =
        capturaNotaPendenteRepository
            .findByIdAndUsuarioId(capturaId, usuarioId)
            .orElseThrow(
                () -> new CapturaNotaPendenteNaoEncontradaException("Captura não encontrada."));

    byte[] bytes = r2StorageService.download(captura.getR2Key());
    return new ImagemCaptura(bytes, captura.getContentType());
  }

  private CapturaPendenteResponse toResponse(CapturaNotaPendente captura) {
    return new CapturaPendenteResponse(
        captura.getId(),
        captura.getStatus(),
        parseExtracao(captura.getExtracaoJson()),
        captura.getMensagemErro(),
        captura.getCriadaEm());
  }

  private NotaExtracaoResponse parseExtracao(String extracaoJson) {
    if (extracaoJson == null) {
      return null;
    }
    try {
      return objectMapper.readValue(extracaoJson, NotaExtracaoResponse.class);
    } catch (JacksonException e) {
      log.warn("Falha ao desserializar extração persistida: {}", e.getMessage());
      return null;
    }
  }

  public record ImagemCaptura(byte[] bytes, String contentType) {}
}
