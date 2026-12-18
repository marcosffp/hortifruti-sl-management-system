package com.hortifruti.sl.hortifruti.controller.billet;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.hortifruti.sl.hortifruti.service.billet.BilletCancelResult;
import com.hortifruti.sl.hortifruti.service.billet.BilletService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

/** AUD-015: o texto de sucesso não pode acompanhar um status de erro (409). */
class BilletControllerCancelTest {

  BilletService service = mock(BilletService.class);
  BilletController controller = new BilletController(service);

  @Test
  @DisplayName("Baixa aceita (2xx): mantém 'Boleto cancelado com sucesso'")
  void sucessoMantemTexto() throws Exception {
    when(service.cancelBillet(1L))
        .thenReturn(
            new BilletCancelResult(
                BilletCancelResult.Outcome.BAIXA_ACEITA_COM_CORPO, "Boleto baixado com sucesso."));

    ResponseEntity<String> r = controller.cancelBillet(1L);

    assertThat(r.getStatusCode()).isEqualTo(HttpStatus.OK);
    assertThat(r.getBody()).isEqualTo("Boleto cancelado com sucesso");
  }

  @Test
  @DisplayName(
      "409 (boleto em baixa/liquidação): status preservado e corpo traz a mensagem REAL, não 'sucesso'")
  void conflitoNaoDizSucesso() throws Exception {
    when(service.cancelBillet(1L))
        .thenReturn(
            new BilletCancelResult(
                BilletCancelResult.Outcome.EM_PROCESSO_DE_BAIXA_OU_LIQUIDACAO,
                "O boleto já está em processo de cancelamento ou já foi liquidado."));

    ResponseEntity<String> r = controller.cancelBillet(1L);

    assertThat(r.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
    assertThat(r.getBody())
        .contains("já está em processo de cancelamento")
        .doesNotContain("sucesso");
  }

  @Test
  @DisplayName("Baixa por nosso número também não afirma sucesso em 409")
  void conflitoPorNumero() {
    when(service.cancelBilletByNumber("NN-1"))
        .thenReturn(
            new BilletCancelResult(
                BilletCancelResult.Outcome.EM_PROCESSO_DE_BAIXA_OU_LIQUIDACAO, "em liquidação"));

    ResponseEntity<String> r = controller.cancelBilletByNumber("NN-1");

    assertThat(r.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
    assertThat(r.getBody()).isEqualTo("em liquidação");
  }
}
