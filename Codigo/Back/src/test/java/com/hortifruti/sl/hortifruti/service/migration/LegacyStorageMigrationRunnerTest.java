package com.hortifruti.sl.hortifruti.service.migration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;

class LegacyStorageMigrationRunnerTest {

  @Test
  void runRetornaImediatamenteEMigraEmSegundoPlano() throws Exception {
    LegacyStorageMigrationService service = mock(LegacyStorageMigrationService.class);
    CountDownLatch started = new CountDownLatch(1);
    CountDownLatch release = new CountDownLatch(1);
    AtomicBoolean finished = new AtomicBoolean();
    when(service.migrate(anyBoolean()))
        .thenAnswer(
            inv -> {
              started.countDown();
              release.await(5, TimeUnit.SECONDS);
              finished.set(true);
              return null;
            });

    LegacyStorageMigrationRunner runner = new LegacyStorageMigrationRunner(service, false);
    long t0 = System.nanoTime();
    runner.run(null);
    long ms = (System.nanoTime() - t0) / 1_000_000;

    // run() não esperou a migração terminar (ela ainda está bloqueada em release).
    assertThat(started.await(2, TimeUnit.SECONDS)).isTrue();
    assertThat(finished.get()).isFalse();
    assertThat(ms).isLessThan(1000);
    release.countDown();
  }

  @Test
  void erroNaMigracaoNaoPropaga() throws Exception {
    LegacyStorageMigrationService service = mock(LegacyStorageMigrationService.class);
    when(service.migrate(anyBoolean())).thenThrow(new IllegalStateException("boom"));

    new LegacyStorageMigrationRunner(service, true).migrate(); // não lança
  }
}
