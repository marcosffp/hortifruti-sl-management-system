package com.hortifruti.sl.hortifruti.service.scheduler;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import java.math.BigDecimal;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

/** Tamanho do banco e limite de 80% de 1024 MB (antes da Etapa 2.1-e). */
class DatabaseStorageMonitorServiceTest {

  EntityManager em = mock(EntityManager.class);
  Query query = mock(Query.class);
  DatabaseStorageMonitorService service = new DatabaseStorageMonitorService();

  private void resultado(List<?> r) {
    ReflectionTestUtils.setField(service, "entityManager", em);
    when(em.createNativeQuery(org.mockito.ArgumentMatchers.anyString())).thenReturn(query);
    when(query.getResultList()).thenReturn((List) r);
  }

  @Test
  void leOTamanhoRetornadoPelaConsulta() {
    resultado(List.of("123.45"));
    assertThat(service.getDatabaseSizeInMB()).isEqualByComparingTo("123.45");
  }

  @Test
  void semResultadoOuNuloDevolveZero() {
    resultado(Collections.emptyList());
    assertThat(service.getDatabaseSizeInMB()).isEqualByComparingTo(BigDecimal.ZERO);
    resultado(Collections.singletonList(null));
    assertThat(service.getDatabaseSizeInMB()).isEqualByComparingTo(BigDecimal.ZERO);
  }

  @Test
  void limitesEFronteiraDoAlerta() {
    assertThat(service.getMaxStorageInMB()).isEqualByComparingTo("1024");
    assertThat(service.getThresholdSizeInMB()).isEqualByComparingTo("819.2");

    resultado(List.of("819.19"));
    assertThat(service.isDatabaseOverThreshold()).isFalse();
    resultado(List.of("819.2"));
    assertThat(service.isDatabaseOverThreshold()).isTrue();
  }
}
