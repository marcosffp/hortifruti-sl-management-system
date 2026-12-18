package com.hortifruti.sl.hortifruti.service.invoice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hortifruti.sl.hortifruti.integration.focus.FocusFile;
import com.hortifruti.sl.hortifruti.model.purchase.CombinedScore;
import com.hortifruti.sl.hortifruti.service.purchase.combinedscore.CombinedScoreService;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

/**
 * Etapa 1: o armazenamento de XML/DANFE não faz mais HTTP dentro de transação. A fase de
 * comunicação (Focus NFe) é separada da de persistência (R2 + banco no {@link
 * FiscalNoteXmlStorageStore}); e como nada aqui é transacional, a auto-invocação que anulava o
 * {@code REQUIRES_NEW} (AUD-011) deixou de importar.
 */
class FiscalNoteXmlStorageServiceTest {

  FiscalNoteIssuancePoller poller = mock(FiscalNoteIssuancePoller.class);
  FiscalNoteXmlStorageStore store = mock(FiscalNoteXmlStorageStore.class);
  FiscalNoteFocusNfeClient focus = mock(FiscalNoteFocusNfeClient.class);
  CombinedScoreService scores = mock(CombinedScoreService.class);
  FiscalNoteXmlStorageService service;
  ObjectMapper mapper = new ObjectMapper();
  NfMetadata metadata = new NfMetadata("123", "ACME", BigDecimal.TEN, LocalDate.of(2026, 3, 2));

  @BeforeEach
  void setUp() {
    service = new FiscalNoteXmlStorageService(poller, store, focus, scores);
  }

  @Test
  @DisplayName(
      "Nenhum método da classe é @Transactional (jakarta nem Spring): HTTP e R2 sem transação")
  void semTransacao() {
    boolean algum =
        Arrays.stream(FiscalNoteXmlStorageService.class.getDeclaredMethods())
            .anyMatch(
                m ->
                    m.isAnnotationPresent(jakarta.transaction.Transactional.class)
                        || m.isAnnotationPresent(
                            org.springframework.transaction.annotation.Transactional.class));
    assertThat(algum).isFalse();
    assertThat(
            FiscalNoteXmlStorageService.class.isAnnotationPresent(
                org.springframework.transaction.annotation.Transactional.class))
        .isFalse();
  }

  @Test
  @DisplayName("ensureSaved: consulta e downloads (HTTP) ANTES de qualquer persistência")
  void comunicacaoAntesDePersistencia() throws Exception {
    when(store.hasXmlContent("r1")).thenReturn(false);
    var node =
        mapper.readTree("{\"status\":\"autorizado\",\"caminho_xml_nota_fiscal\":\"/xml/r1.xml\"}");
    when(focus.fetchStatus("r1")).thenReturn(node);
    when(focus.downloadFileBytes("/xml/r1.xml", FocusFile.XML)).thenReturn(new byte[] {1});
    when(focus.downloadDanfeBytesBestEffort(node, "r1")).thenReturn(new byte[] {2});
    when(focus.extractMetadata(node, "r1")).thenReturn(metadata);

    service.ensureSaved("r1");

    InOrder ordem = inOrder(focus, store);
    ordem.verify(focus).fetchStatus("r1");
    ordem.verify(focus).downloadFileBytes(eq("/xml/r1.xml"), any());
    ordem.verify(focus).downloadDanfeBytesBestEffort(node, "r1");
    ordem.verify(store).persistIfAbsent(eq("r1"), anyString(), any(), eq(metadata));
  }

  @Test
  @DisplayName("ensureSaved: nota não autorizada ou sem XML => nada é baixado nem persistido")
  void naoAutorizadaNaoPersiste() throws Exception {
    when(store.hasXmlContent("r1")).thenReturn(false);
    when(focus.fetchStatus("r1"))
        .thenReturn(mapper.readTree("{\"status\":\"processando_autorizacao\"}"));

    service.ensureSaved("r1");

    verify(focus, never()).downloadFileBytes(anyString(), any());
    verify(store, never()).persistIfAbsent(anyString(), anyString(), any(), any());
  }

  @Test
  @DisplayName("ensureSaved: falha de rede é engolida (best-effort), nada persistido")
  void falhaDeRedeEhBestEffort() throws Exception {
    when(store.hasXmlContent("r1")).thenReturn(false);
    when(focus.fetchStatus("r1")).thenThrow(new RuntimeException("Focus fora"));

    service.ensureSaved("r1"); // não lança

    verify(store, never()).persistIfAbsent(anyString(), anyString(), any(), any());
  }

  @Test
  @DisplayName("ensureSaved: XML já salvo => nenhuma chamada HTTP")
  void jaSalvoNaoFazHttp() {
    when(store.hasXmlContent("r1")).thenReturn(true);

    service.ensureSaved("r1");

    org.mockito.Mockito.verifyNoInteractions(focus);
  }

  @Test
  @DisplayName(
      "findByPeriod: uma ref problemática não impede as demais (sem transação para envenenar)")
  void refComFalhaNaoImpedeAsOutras() throws Exception {
    CombinedScore a = CombinedScore.builder().id(1L).invoiceRef("ruim").build();
    CombinedScore b = CombinedScore.builder().id(2L).invoiceRef("boa").build();
    when(scores.getCombinedScoresWithInvoice(any(), any())).thenReturn(List.of(a, b));
    when(store.hasXmlContent(anyString())).thenReturn(false);
    when(focus.fetchStatus("ruim")).thenThrow(new RuntimeException("timeout"));
    var node =
        mapper.readTree("{\"status\":\"autorizado\",\"caminho_xml_nota_fiscal\":\"/x.xml\"}");
    when(focus.fetchStatus("boa")).thenReturn(node);
    when(focus.downloadFileBytes(eq("/x.xml"), any())).thenReturn(new byte[] {1});
    when(focus.extractMetadata(node, "boa")).thenReturn(metadata);

    service.findByPeriod(LocalDate.of(2026, 3, 1), LocalDate.of(2026, 3, 31));

    verify(store).persistIfAbsent(eq("boa"), anyString(), any(), eq(metadata));
    verify(store).findByPeriod(any(), any());
  }

  @Test
  @DisplayName("saveAuthorizedNote: NF de anulação grava com o nome de cliente informado")
  void notaDeAnulacaoUsaNomeInformado() throws Exception {
    var node =
        mapper.readTree("{\"status\":\"autorizado\",\"caminho_xml_nota_fiscal\":\"/a.xml\"}");
    when(store.hasXmlContent("anul")).thenReturn(false);
    when(focus.downloadFileBytes(eq("/a.xml"), any())).thenReturn(new byte[] {1});
    when(focus.extractMetadata(node, "anul")).thenReturn(metadata);

    service.saveAuthorizedNote("anul", node, "ANULAÇÃO ACME");

    verify(store)
        .persistIfAbsent(
            eq("anul"),
            anyString(),
            any(),
            eq(new NfMetadata("123", "ANULAÇÃO ACME", BigDecimal.TEN, LocalDate.of(2026, 3, 2))));
  }

  @Test
  @DisplayName("saveAuthorizedNote: XML indisponível => não persiste nem lança")
  void notaSemXmlNaoPersiste() throws Exception {
    when(store.hasXmlContent("anul")).thenReturn(false);

    service.saveAuthorizedNote("anul", mapper.readTree("{\"status\":\"autorizado\"}"), "X");

    verify(store, never()).persistIfAbsent(anyString(), anyString(), any(), any());
  }
}
