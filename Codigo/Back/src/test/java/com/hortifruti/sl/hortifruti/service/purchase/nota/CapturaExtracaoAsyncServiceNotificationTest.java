package com.hortifruti.sl.hortifruti.service.purchase.nota;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hortifruti.sl.hortifruti.dto.purchase.nota.NotaExtracaoResponse;
import com.hortifruti.sl.hortifruti.exception.purchase.GeminiExtractionException;
import com.hortifruti.sl.hortifruti.model.purchase.CapturaNotaPendente;
import com.hortifruti.sl.hortifruti.model.purchase.StatusCaptura;
import com.hortifruti.sl.hortifruti.repository.purchase.CapturaNotaPendenteRepository;
import com.hortifruti.sl.hortifruti.service.realtime.RealtimeNotificationRegistry;
import com.hortifruti.sl.hortifruti.service.storage.R2StorageService;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

/**
 * Momento e destinatário das notificações de captura, no produtor (purchase). Escrito antes da
 * Etapa 2.1-d. Usa o registry como mock apenas para observar A CHAMADA (usuário, captura, estado);
 * o payload real é coberto por {@code RealtimeNotificationRegistryTest}.
 */
class CapturaExtracaoAsyncServiceNotificationTest {

  CapturaNotaPendenteRepository repo = mock(CapturaNotaPendenteRepository.class);
  R2StorageService r2 = mock(R2StorageService.class);
  GeminiExtractionService gemini = mock(GeminiExtractionService.class);
  RealtimeNotificationRegistry registry = mock(RealtimeNotificationRegistry.class);
  CapturaExtracaoAsyncService service =
      new CapturaExtracaoAsyncService(repo, r2, gemini, registry, new ObjectMapper());

  private CapturaNotaPendente captura(Long id, Long usuario) {
    return CapturaNotaPendente.builder()
        .id(id)
        .usuarioId(usuario)
        .r2Key("k")
        .contentType("image/jpeg")
        .status(StatusCaptura.RECEBIDA)
        .build();
  }

  private static NotaExtracaoResponse nota() {
    return mock(NotaExtracaoResponse.class);
  }

  @Test
  void sucessoNotificaExtraindoEDepoisProntaParaOUsuarioDaCaptura() throws Exception {
    CapturaNotaPendente c = captura(10L, 5L);
    when(repo.findById(10L)).thenReturn(Optional.of(c));
    when(gemini.extrairMultiplasDeArquivoValidado(any(), anyBoolean()))
        .thenReturn(
            List.of(
                new NotaExtracaoResponse(
                    null, null, null, null, null, null, null, null, null, null)));
    when(r2.download("k")).thenReturn(new byte[] {1});

    service.processar(10L);

    InOrder o = inOrder(repo, registry);
    o.verify(repo).save(c);
    o.verify(registry).notificarCapturaAtualizada(5L, 10L, "EXTRAINDO");
    o.verify(registry).notificarCapturaAtualizada(5L, 10L, "PRONTA");
  }

  @Test
  void falhaNotificaExtraindoEDepoisErro() {
    CapturaNotaPendente c = captura(11L, 6L);
    when(repo.findById(11L)).thenReturn(Optional.of(c));
    when(r2.download("k")).thenThrow(new GeminiExtractionException("sem nota"));

    service.processar(11L);

    InOrder o = inOrder(registry);
    o.verify(registry).notificarCapturaAtualizada(6L, 11L, "EXTRAINDO");
    o.verify(registry).notificarCapturaAtualizada(6L, 11L, "ERRO");
  }

  @Test
  void reprocessamentoAtentoFalhoComExtracaoAnteriorVoltaParaProntaENaoErro() {
    CapturaNotaPendente c = captura(12L, 7L);
    c.setExtracaoJson("{}");
    when(repo.findById(12L)).thenReturn(Optional.of(c));
    when(r2.download("k")).thenThrow(new RuntimeException("rede"));

    service.reprocessarAtento(12L);

    InOrder o = inOrder(registry);
    o.verify(registry).notificarCapturaAtualizada(7L, 12L, "EXTRAINDO");
    o.verify(registry).notificarCapturaAtualizada(7L, 12L, "PRONTA");
    verify(registry, never()).notificarCapturaAtualizada(7L, 12L, "ERRO");
  }

  @Test
  void capturaInexistenteNaoNotificaNinguem() {
    when(repo.findById(13L)).thenReturn(Optional.empty());

    service.processar(13L);

    org.mockito.Mockito.verifyNoInteractions(registry);
  }
}
