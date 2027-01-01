package com.hortifruti.sl.hortifruti.controller.billet;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.hortifruti.sl.hortifruti.service.billet.BilletCancelResult;
import com.hortifruti.sl.hortifruti.service.billet.BilletCancelResult.Outcome;
import com.hortifruti.sl.hortifruti.service.billet.BilletPdf;
import com.hortifruti.sl.hortifruti.service.billet.BilletService;
import org.junit.jupiter.api.Test;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

/**
 * Contrato HTTP do controller de boleto depois que o service passou a devolver tipos de aplicação
 * ({@code BilletPdf}, {@code BilletCancelResult}): status, {@code Content-Type}, {@code
 * Content-Disposition} e corpos são exatamente os de antes.
 */
class BilletControllerHttpContractTest {

  BilletService service = mock(BilletService.class);
  BilletController controller = new BilletController(service);

  @Test
  void pdfComNomeVaiComoAnexoApplicationPdfComStatus200() throws Exception {
    byte[] pdf = {1, 2, 3};
    when(service.generateBillet(1L, "SN-1", null)).thenReturn(new BilletPdf(pdf, "BOL-SN-1.pdf"));

    ResponseEntity<byte[]> r = controller.generateBillet(1L, "SN-1", null);

    assertThat(r.getStatusCode()).isEqualTo(HttpStatus.OK);
    assertThat(r.getBody()).isEqualTo(pdf);
    assertThat(r.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_PDF);
    ContentDisposition cd =
        ContentDisposition.parse(r.getHeaders().getFirst(HttpHeaders.CONTENT_DISPOSITION));
    assertThat(cd.getType()).isEqualTo("form-data");
    assertThat(cd.getName()).isEqualTo("attachment");
    assertThat(cd.getFilename()).isEqualTo("BOL-SN-1.pdf");
  }

  @Test
  void pdfVazioDeAmbienteBloqueadoNaoTemContentDisposition() throws Exception {
    when(service.issueCopy(2L)).thenReturn(BilletPdf.empty());

    ResponseEntity<byte[]> r = controller.issueCopy(2L);

    assertThat(r.getStatusCode()).isEqualTo(HttpStatus.OK);
    assertThat(r.getBody()).isEmpty();
    assertThat(r.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_PDF);
    assertThat(r.getHeaders().containsHeader(HttpHeaders.CONTENT_DISPOSITION)).isFalse();
  }

  @Test
  void arquivoGuardadoUsaOMesmoContratoDePdf() {
    when(service.getStoredBilletFile(3L)).thenReturn(new BilletPdf(new byte[] {9}, "BOL-X.pdf"));

    ResponseEntity<byte[]> r = controller.downloadStoredBillet(3L);

    assertThat(r.getStatusCode()).isEqualTo(HttpStatus.OK);
    assertThat(r.getHeaders().getContentDisposition().getFilename()).isEqualTo("BOL-X.pdf");
  }

  @Test
  void cancelamentoMapeiaCadaDesfechoNoStatusHttpOriginal() throws Exception {
    when(service.cancelBillet(1L))
        .thenReturn(new BilletCancelResult(Outcome.BAIXA_ACEITA_COM_CORPO, "x"));
    when(service.cancelBillet(2L)).thenReturn(new BilletCancelResult(Outcome.BAIXADO, null));
    when(service.cancelBillet(3L))
        .thenReturn(
            new BilletCancelResult(Outcome.EM_PROCESSO_DE_BAIXA_OU_LIQUIDACAO, "em processo"));

    ResponseEntity<String> aceita = controller.cancelBillet(1L);
    ResponseEntity<String> baixado = controller.cancelBillet(2L);
    ResponseEntity<String> conflito = controller.cancelBillet(3L);

    assertThat(aceita.getStatusCode()).isEqualTo(HttpStatus.OK);
    assertThat(aceita.getBody()).isEqualTo("Boleto cancelado com sucesso");
    assertThat(baixado.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
    assertThat(baixado.getBody()).isEqualTo("Boleto cancelado com sucesso");
    assertThat(conflito.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
    assertThat(conflito.getBody()).isEqualTo("em processo");
  }
}
