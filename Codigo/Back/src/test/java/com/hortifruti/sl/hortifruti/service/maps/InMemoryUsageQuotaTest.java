package com.hortifruti.sl.hortifruti.service.maps;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.hortifruti.sl.hortifruti.exception.maps.MapsQuotaExceededException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class InMemoryUsageQuotaTest {

  @Test
  @DisplayName(
      "Cota por pessoa e por operação: esgotar uma não afeta outra pessoa nem outra operação")
  void independentes() {
    InMemoryUsageQuota quota = new InMemoryUsageQuota(3, 2, 1);

    for (int i = 0; i < 3; i++) quota.consume(MapsOperation.AUTOCOMPLETE, "ana");
    assertThatThrownBy(() -> quota.consume(MapsOperation.AUTOCOMPLETE, "ana"))
        .isInstanceOf(MapsQuotaExceededException.class);

    quota.consume(MapsOperation.AUTOCOMPLETE, "bia"); // outra pessoa
    quota.consume(MapsOperation.DETAILS, "ana"); // outra operação
    quota.consume(MapsOperation.ROUTE, "ana");
    assertThatThrownBy(() -> quota.consume(MapsOperation.ROUTE, "ana"))
        .isInstanceOf(MapsQuotaExceededException.class);
  }

  @Test
  @DisplayName("Teto de memória: chaves novas além do limite dividem um bucket por operação")
  void tetoDeBuckets() {
    InMemoryUsageQuota quota = new InMemoryUsageQuota(1_000_000, 1, 1);
    for (int i = 0; i < InMemoryUsageQuota.MAX_BUCKETS + 500; i++) {
      quota.consume(MapsOperation.AUTOCOMPLETE, "u" + i);
    }
    assertThat(quota.bucketCount()).isLessThanOrEqualTo(InMemoryUsageQuota.MAX_BUCKETS + 1);
  }

  @Test
  @DisplayName("Sujeito ausente é tratado como 'anônimo' (bucket único), nunca como ilimitado")
  void semSujeito() {
    InMemoryUsageQuota quota = new InMemoryUsageQuota(1, 1, 1);
    quota.consume(MapsOperation.DETAILS, null);
    assertThatThrownBy(() -> quota.consume(MapsOperation.DETAILS, ""))
        .isInstanceOf(MapsQuotaExceededException.class);
  }
}
