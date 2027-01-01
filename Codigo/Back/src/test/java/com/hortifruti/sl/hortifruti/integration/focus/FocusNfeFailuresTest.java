package com.hortifruti.sl.hortifruti.integration.focus;

import static org.assertj.core.api.Assertions.assertThat;

import com.hortifruti.sl.hortifruti.exception.invoice.InvoiceException;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;

class FocusNfeFailuresTest {

  @Test
  void naoEncontradoEmQualquerPontoDaCadeia() {
    Throwable notFound =
        HttpClientErrorException.create(HttpStatus.NOT_FOUND, "nf", null, null, null);
    assertThat(FocusNfeFailures.isNotFound(new InvoiceException("x", notFound))).isTrue();
    assertThat(FocusNfeFailures.isNotFound(notFound)).isTrue();
  }

  @Test
  void outrosErrosNaoSaoNaoEncontrado() {
    assertThat(FocusNfeFailures.isNotFound(null)).isFalse();
    assertThat(
            FocusNfeFailures.isNotFound(
                new InvoiceException(
                    "x",
                    HttpClientErrorException.create(
                        HttpStatus.UNPROCESSABLE_ENTITY, "x", null, null, null))))
        .isFalse();
    assertThat(
            FocusNfeFailures.isNotFound(
                new InvoiceException("x", new ResourceAccessException("t"))))
        .isFalse();
  }

  @Test
  void rejeicaoDoClienteEFalhaDeRede() {
    assertThat(
            FocusNfeFailures.isClientRejection(
                HttpClientErrorException.create(
                    HttpStatus.UNPROCESSABLE_ENTITY, "x", null, null, null)))
        .isTrue();
    assertThat(
            FocusNfeFailures.isClientRejection(
                HttpServerErrorException.create(HttpStatus.BAD_GATEWAY, "x", null, null, null)))
        .isFalse();
    assertThat(FocusNfeFailures.isNetworkFailure(new ResourceAccessException("t"))).isTrue();
    assertThat(FocusNfeFailures.isNetworkFailure(new InvoiceException("x"))).isFalse();
  }
}
