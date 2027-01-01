package com.hortifruti.sl.hortifruti.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

class AsyncExecutorConfigTest {

  @Test
  @DisplayName("Executores têm pool e fila LIMITADOS (a fila padrão do Boot é ilimitada)")
  void executoresSaoLimitados() {
    AsyncExecutorConfig config = new AsyncExecutorConfig(new MockEnvironment());

    for (ThreadPoolTaskExecutor e :
        new ThreadPoolTaskExecutor[] {
          config.fiscalTaskExecutor(),
          config.invoiceBilletTaskExecutor(),
          config.notificationTaskExecutor(),
          config.extractionTaskExecutor()
        }) {
      assertThat(e.getQueueCapacity()).isBetween(1, 1000);
      assertThat(e.getMaxPoolSize()).isBetween(1, 16);
      assertThat(e.getThreadNamePrefix()).endsWith("-async-");
    }
  }

  @Test
  @DisplayName("Dimensionamento é ajustável por propriedade async.<nome>.*")
  void ajustavelPorPropriedade() {
    MockEnvironment env =
        new MockEnvironment()
            .withProperty("async.fiscal.core-size", "1")
            .withProperty("async.fiscal.max-size", "2")
            .withProperty("async.fiscal.queue-capacity", "3");

    ThreadPoolTaskExecutor e = new AsyncExecutorConfig(env).fiscalTaskExecutor();

    assertThat(e.getCorePoolSize()).isEqualTo(1);
    assertThat(e.getMaxPoolSize()).isEqualTo(2);
    assertThat(e.getQueueCapacity()).isEqualTo(3);
  }

  @Test
  @DisplayName(
      "Pool e fila cheios: a submissão é REJEITADA (não acumula nem roda na thread chamadora)")
  void rejeitaQuandoCheio() throws Exception {
    MockEnvironment env =
        new MockEnvironment()
            .withProperty("async.fiscal.core-size", "1")
            .withProperty("async.fiscal.max-size", "1")
            .withProperty("async.fiscal.queue-capacity", "1");
    ThreadPoolTaskExecutor executor = new AsyncExecutorConfig(env).fiscalTaskExecutor();
    executor.initialize();
    CountDownLatch segura = new CountDownLatch(1);
    CountDownLatch iniciou = new CountDownLatch(1);
    try {
      executor.execute(
          () -> {
            iniciou.countDown();
            try {
              segura.await(10, TimeUnit.SECONDS);
            } catch (InterruptedException ignored) {
              Thread.currentThread().interrupt();
            }
          });
      assertThat(iniciou.await(5, TimeUnit.SECONDS)).isTrue();
      executor.execute(() -> {}); // ocupa a única vaga da fila

      assertThatThrownBy(() -> executor.execute(() -> {}))
          .isInstanceOf(RejectedExecutionException.class);
    } finally {
      segura.countDown();
      executor.shutdown();
    }
  }

  @Test
  @DisplayName("Existe handler para exceções de @Async void (antes: só o log padrão, sem contexto)")
  void handlerDeExcecaoNaoLanca() throws Exception {
    AsyncExecutorConfig config = new AsyncExecutorConfig(new MockEnvironment());
    var handler = config.getAsyncUncaughtExceptionHandler();
    assertThat(handler).isNotNull();
    handler.handleUncaughtException(
        new IllegalStateException("x"), Object.class.getMethod("toString"));
  }
}
