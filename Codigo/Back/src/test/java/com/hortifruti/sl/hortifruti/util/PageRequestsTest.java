package com.hortifruti.sl.hortifruti.util;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.hortifruti.sl.hortifruti.exception.InvalidRequestException;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Sort;

class PageRequestsTest {

  @Test
  void tamanhosAteOTetoPassamIntactos() {
    assertThat(PageRequests.of(2, 20).getPageSize()).isEqualTo(20);
    assertThat(PageRequests.of(0, 100).getPageSize()).isEqualTo(100);
    assertThat(PageRequests.of(3, 10).getPageNumber()).isEqualTo(3);
  }

  @Test
  void tamanhoAcimaDoTetoEReduzidoSemErro() {
    assertThat(PageRequests.of(0, 101).getPageSize()).isEqualTo(PageRequests.MAX_PAGE_SIZE);
    assertThat(PageRequests.of(0, 1_000_000, Sort.by("id")).getPageSize()).isEqualTo(100);
    assertThat(PageRequests.clampSize(Integer.MAX_VALUE)).isEqualTo(100);
  }

  @Test
  void paginaNegativaETamanhoNaoPositivoContinuamRejeitados() {
    assertThatThrownBy(() -> PageRequests.of(-1, 10))
        .isInstanceOf(InvalidRequestException.class)
        .hasMessage("Número da página inválido: deve ser maior ou igual a 0.");
    assertThatThrownBy(() -> PageRequests.of(0, 0))
        .isInstanceOf(InvalidRequestException.class)
        .hasMessage("Tamanho da página inválido: deve ser maior ou igual a 1.");
    assertThatThrownBy(() -> PageRequests.of(0, -5)).isInstanceOf(InvalidRequestException.class);
  }

  @Test
  void ordenacaoEPreservada() {
    assertThat(PageRequests.of(0, 10, Sort.by("name").descending()).getSort())
        .isEqualTo(Sort.by("name").descending());
  }
}
