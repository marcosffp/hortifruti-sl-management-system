package com.hortifruti.sl.hortifruti.service.invoice.annulment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hortifruti.sl.hortifruti.dto.invoice.AnnulmentResponse;
import com.hortifruti.sl.hortifruti.exception.invoice.InvoiceException;
import com.hortifruti.sl.hortifruti.integration.focus.FocusNfeApiClient;
import com.hortifruti.sl.hortifruti.model.invoice.AnnulmentStatus;
import com.hortifruti.sl.hortifruti.model.invoice.FiscalNoteAnnulment;
import com.hortifruti.sl.hortifruti.repository.invoice.FiscalNoteAnnulmentRepository;
import com.hortifruti.sl.hortifruti.service.invoice.FiscalNoteXmlStorageService;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.util.ReflectionTestUtils;

@ExtendWith(MockitoExtension.class)
class InvoiceAnnulmentServiceTest {

  private static final String ORIGINAL_REF = "89b146a1-848f-4b97-98f7-03087f525397";
  private static final String KEY = "31261127540906000155550010000011991983428932";

  @Mock private FocusNfeApiClient focus;
  @Mock private AnnulmentPoller poller;
  @Mock private FiscalNoteXmlStorageService xmlStorageService;
  @Mock private FiscalNoteAnnulmentRepository repository;

  private InvoiceAnnulmentService service;

  @BeforeEach
  void setUp() {
    ObjectMapper mapper = new ObjectMapper();
    AnnulmentInvoicePayload payload = new AnnulmentInvoicePayload();
    ReflectionTestUtils.setField(payload, "focusNfeCnpjEmitente", "27540906000155");
    AnnulmentStatusUpdater updater =
        new AnnulmentStatusUpdater(focus, repository, mapper, xmlStorageService);
    service = new InvoiceAnnulmentService(focus, payload, updater, poller, repository, mapper);
  }

  private String originalJson(String status) {
    return """
        {"status": "%s", "numero": "1199", "chave_nfe": "NFe%s",
         "requisicao_nota_fiscal": {"cnpj_destinatario": "60532103000124",
           "items": [{"codigo_produto": "166", "descricao": "UVA", "codigo_ncm": "08061000",
                      "valor_bruto": "26.00"}]}}
        """
        .formatted(status, KEY);
  }

  @Test
  void rejectsWhenOriginalNotAuthorized() {
    when(focus.sendGetRequest(ORIGINAL_REF, 1)).thenReturn(originalJson("cancelado"));

    assertThatThrownBy(() -> service.annul(ORIGINAL_REF))
        .isInstanceOf(InvoiceException.class)
        .hasMessageContaining("autorizada");
    verify(focus, never()).sendRequest(anyString(), anyString());
  }

  @Test
  void rejectsWhenActiveAnnulmentExists() {
    FiscalNoteAnnulment existing =
        FiscalNoteAnnulment.builder().originalNumber("1199").annulmentRef("x").build();
    existing.applyStatus(AnnulmentStatus.AUTHORIZED);
    when(repository.findByOriginalRefAndActiveSlot(ORIGINAL_REF, 1))
        .thenReturn(Optional.of(existing));

    assertThatThrownBy(() -> service.annul(ORIGINAL_REF))
        .isInstanceOf(InvoiceException.class)
        .hasMessageContaining("Já existe");
    verify(focus, never()).sendRequest(anyString(), anyString());
  }

  @Test
  void sendsNoteAndKeepsProcessingUntilPolled() {
    when(focus.sendGetRequest(ORIGINAL_REF, 1)).thenReturn(originalJson("autorizado"));
    when(repository.saveAndFlush(any(FiscalNoteAnnulment.class))).thenAnswer(i -> i.getArgument(0));
    when(focus.sendRequest(anyString(), anyString()))
        .thenReturn("{\"status\": \"processando_autorizacao\"}");

    AnnulmentResponse response = service.annul(ORIGINAL_REF);

    assertThat(response.status()).isEqualTo(AnnulmentStatus.PROCESSING);
    assertThat(response.originalNumber()).isEqualTo("1199");
    assertThat(response.originalAccessKey()).isEqualTo(KEY);
    verify(poller).poll(response.annulmentRef());
  }

  @Test
  void releasesOriginalWhenFocusRejectsImmediately() {
    when(focus.sendGetRequest(ORIGINAL_REF, 1)).thenReturn(originalJson("autorizado"));
    when(repository.saveAndFlush(any(FiscalNoteAnnulment.class))).thenAnswer(i -> i.getArgument(0));
    when(repository.save(any(FiscalNoteAnnulment.class))).thenAnswer(i -> i.getArgument(0));
    when(focus.sendRequest(anyString(), anyString()))
        .thenReturn(
            "{\"status\": \"erro_autorizacao\", \"status_sefaz\": \"598\","
                + " \"mensagem_sefaz\": \"Rejeição: teste\"}");

    AnnulmentResponse response = service.annul(ORIGINAL_REF);

    assertThat(response.status()).isEqualTo(AnnulmentStatus.REJECTED);
    assertThat(response.sefazMessage()).contains("Rejeição: teste");
    verify(poller, never()).poll(anyString());
  }

  @Test
  void releasesOriginalWhenPostFailsAndFocusDoesNotKnowTheRef() {
    when(focus.sendGetRequest(eq(ORIGINAL_REF), anyInt())).thenReturn(originalJson("autorizado"));
    when(repository.saveAndFlush(any(FiscalNoteAnnulment.class))).thenAnswer(i -> i.getArgument(0));
    when(repository.save(any(FiscalNoteAnnulment.class))).thenAnswer(i -> i.getArgument(0));
    when(focus.sendRequest(anyString(), anyString())).thenThrow(new InvoiceException("422 boom"));
    when(focus.sendGetRequest(
            org.mockito.ArgumentMatchers.argThat(r -> !ORIGINAL_REF.equals(r)), anyInt()))
        .thenThrow(new InvoiceException("404"));

    assertThatThrownBy(() -> service.annul(ORIGINAL_REF))
        .isInstanceOf(InvoiceException.class)
        .hasMessageContaining("anulação");
    verify(repository).save(any(FiscalNoteAnnulment.class));
  }

  @Test
  void blocksConcurrentDuplicateViaUniqueConstraint() {
    when(focus.sendGetRequest(ORIGINAL_REF, 1)).thenReturn(originalJson("autorizado"));
    when(repository.saveAndFlush(any(FiscalNoteAnnulment.class)))
        .thenThrow(new DataIntegrityViolationException("dup"));

    assertThatThrownBy(() -> service.annul(ORIGINAL_REF))
        .isInstanceOf(InvoiceException.class)
        .hasMessageContaining("em andamento");
    verify(focus, never()).sendRequest(anyString(), anyString());
  }

  @Test
  void storesXmlForReportWhenSefazAuthorizes() throws Exception {
    FiscalNoteAnnulment annulment =
        FiscalNoteAnnulment.builder().originalNumber("1199").annulmentRef("ann-ref").build();
    annulment.applyStatus(AnnulmentStatus.PROCESSING);
    when(repository.save(any(FiscalNoteAnnulment.class))).thenAnswer(i -> i.getArgument(0));
    // A resposta do POST síncrono não traz requisicao_nota_fiscal; a consulta completa traz.
    when(focus.sendGetRequest("ann-ref", 1))
        .thenReturn(
            """
            {"status": "autorizado", "numero": "1210",
             "requisicao_nota_fiscal": {"nome_destinatario": "ALIMED SAUDE LTDA"}}
            """);
    AnnulmentStatusUpdater updater =
        new AnnulmentStatusUpdater(focus, repository, new ObjectMapper(), xmlStorageService);

    FiscalNoteAnnulment result =
        updater.apply(
            annulment,
            new ObjectMapper()
                .readTree(
                    """
                    {"status": "autorizado", "numero": "1210", "status_sefaz": "100",
                     "chave_nfe": "NFe%s"}
                    """
                        .formatted(KEY)));

    assertThat(result.getStatus()).isEqualTo(AnnulmentStatus.AUTHORIZED);
    assertThat(result.getAnnulmentNumber()).isEqualTo("1210");
    verify(xmlStorageService)
        .saveAuthorizedNote(eq("ann-ref"), any(), eq("ALIMED SAUDE LTDA (anulação NF-e 1199)"));
  }
}
