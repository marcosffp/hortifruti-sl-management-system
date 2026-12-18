package com.hortifruti.sl.hortifruti.service.purchase.combinedscore;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.hortifruti.sl.hortifruti.exception.purchase.CombinedScoreException;
import com.hortifruti.sl.hortifruti.mapper.purchase.CombinedScoreMapper;
import com.hortifruti.sl.hortifruti.model.purchase.CombinedScore;
import com.hortifruti.sl.hortifruti.model.purchase.GroupedProduct;
import com.hortifruti.sl.hortifruti.repository.purchase.ClientRepository;
import com.hortifruti.sl.hortifruti.repository.purchase.CombinedScoreRepository;
import com.hortifruti.sl.hortifruti.repository.purchase.GroupedProductRepository;
import com.hortifruti.sl.hortifruti.repository.purchase.PurchaseRepository;
import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/** Total do agrupamento = soma dos produtos agrupados (recálculo). Antes da Etapa 2.2. */
class CombinedScoreRecalculateTotalCharacterizationTest {

  CombinedScoreRepository repo = mock(CombinedScoreRepository.class);
  CombinedScoreService service =
      new CombinedScoreService(
          repo,
          mock(CombinedScoreMapper.class),
          mock(ClientRepository.class),
          mock(PurchaseRepository.class),
          mock(GroupedProductService.class),
          mock(GroupedProductRepository.class),
          mock(CombinedScorePhotoService.class));

  private static GroupedProduct gp(String v) {
    return GroupedProduct.builder().code("c").name("n").totalValue(new BigDecimal(v)).build();
  }

  @Test
  void somaOsTotaisDosProdutosAgrupadosESalva() {
    CombinedScore cs =
        CombinedScore.builder().id(1L).clientId(10L).totalValue(BigDecimal.ONE).build();
    cs.setGroupedProducts(List.of(gp("30.00"), gp("12.50")));
    when(repo.findById(1L)).thenReturn(Optional.of(cs));

    service.recalculateTotal(1L);

    assertThat(cs.getTotalValue()).isEqualByComparingTo("42.50");
    verify(repo).save(cs);
  }

  @Test
  void semProdutosZeraOTotal() {
    CombinedScore cs =
        CombinedScore.builder().id(1L).clientId(10L).totalValue(BigDecimal.TEN).build();
    cs.setGroupedProducts(List.of());
    when(repo.findById(1L)).thenReturn(Optional.of(cs));

    service.recalculateTotal(1L);

    assertThat(cs.getTotalValue()).isEqualByComparingTo("0");
  }

  @Test
  void agrupamentoInexistenteEhRecusado() {
    when(repo.findById(2L)).thenReturn(Optional.empty());
    assertThatThrownBy(() -> service.recalculateTotal(2L))
        .isInstanceOf(CombinedScoreException.class)
        .hasMessage("Agrupamento com o ID 2 não encontrado.");
  }
}
