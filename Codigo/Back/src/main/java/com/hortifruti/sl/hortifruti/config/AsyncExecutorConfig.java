package com.hortifruti.sl.hortifruti.config;

import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.aop.interceptor.AsyncUncaughtExceptionHandler;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.scheduling.annotation.AsyncConfigurer;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

/**
 * Executores dedicados e LIMITADOS para o {@code @Async} da aplicação. Antes havia um único
 * executor padrão do Spring Boot (fila ilimitada, sem política de rejeição, compartilhado entre
 * pollers fiscais que dormem por minutos, envio de WhatsApp em massa e extração por IA): um surto
 * de um tipo de tarefa enfileirava todos os outros sem limite visível.
 *
 * <p>Política de rejeição: quando pool e fila enchem, a submissão FALHA com {@link
 * RejectedExecutionException} (e é logada em ERROR) em vez de acumular tarefas na memória ou de
 * executar o trabalho lento na thread HTTP chamadora ({@code CallerRunsPolicy}, inadequada para
 * pollers que dormem). Os chamadores que disparam trabalho de apoio (pollers) tratam a rejeição
 * como best-effort — o desfecho é recuperado pela conciliação de {@code ExternalOperation} ou pelas
 * redes de segurança de download.
 *
 * <p>Dimensionamento (ajustável por propriedade {@code async.<nome>.core-size|max-size|
 * queue-capacity}) é um ponto de partida conservador, NÃO medido em produção.
 */
@Slf4j
@Configuration
public class AsyncExecutorConfig implements AsyncConfigurer {

  public static final String FISCAL = "fiscalTaskExecutor";
  public static final String INVOICE_BILLET = "invoiceBilletTaskExecutor";
  public static final String NOTIFICATION = "notificationTaskExecutor";
  public static final String EXTRACTION = "extractionTaskExecutor";
  public static final String DEFAULT = "defaultAsyncTaskExecutor";

  private final Environment env;

  public AsyncExecutorConfig(Environment env) {
    this.env = env;
  }

  /** Pollers de NF-e/anulação: tarefas longas (minutos) mas quase só dormindo. */
  @Bean(name = FISCAL)
  public ThreadPoolTaskExecutor fiscalTaskExecutor() {
    return build("fiscal", "fiscal-async-", 4, 8, 100);
  }

  /** Fluxo NF + boleto: cada execução segura a thread por até ~2 min aguardando a Sefaz. */
  @Bean(name = INVOICE_BILLET)
  public ThreadPoolTaskExecutor invoiceBilletTaskExecutor() {
    return build("invoice-billet", "invoice-billet-async-", 2, 4, 10);
  }

  /** Envio em massa de WhatsApp (intercala {@code sleep} entre documentos). */
  @Bean(name = NOTIFICATION)
  public ThreadPoolTaskExecutor notificationTaskExecutor() {
    return build("notification", "notification-async-", 2, 2, 10);
  }

  /** Extração de notas por IA (chamadas externas lentas). */
  @Bean(name = EXTRACTION)
  public ThreadPoolTaskExecutor extractionTaskExecutor() {
    return build("extraction", "extraction-async-", 2, 4, 50);
  }

  /**
   * Executor de {@code @Async} SEM qualificador. Ao declarar executores próprios o Spring Boot
   * deixa de criar o {@code applicationTaskExecutor}, e um {@code @Async} sem nome cairia no {@code
   * SimpleAsyncTaskExecutor} (uma thread nova por tarefa, ilimitado). Hoje todos os {@code @Async}
   * têm executor nomeado; este é só a rede de segurança para código futuro.
   */
  @Bean(name = DEFAULT)
  public ThreadPoolTaskExecutor defaultAsyncTaskExecutor() {
    return build("default", "default-async-", 2, 4, 50);
  }

  @Override
  public java.util.concurrent.Executor getAsyncExecutor() {
    return defaultAsyncTaskExecutor();
  }

  private ThreadPoolTaskExecutor build(
      String name, String threadPrefix, int core, int max, int queue) {
    String prefix = "async." + name + ".";
    ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
    executor.setThreadNamePrefix(threadPrefix);
    executor.setCorePoolSize(env.getProperty(prefix + "core-size", Integer.class, core));
    executor.setMaxPoolSize(env.getProperty(prefix + "max-size", Integer.class, max));
    executor.setQueueCapacity(env.getProperty(prefix + "queue-capacity", Integer.class, queue));
    executor.setWaitForTasksToCompleteOnShutdown(true);
    executor.setAwaitTerminationSeconds(30);
    ThreadPoolExecutor.AbortPolicy abort = new ThreadPoolExecutor.AbortPolicy();
    executor.setRejectedExecutionHandler(
        (runnable, pool) -> {
          log.error(
              "[Async] Tarefa REJEITADA no executor '{}' (ativos={}, fila={}, tamanho máx={}) —"
                  + " pool e fila cheios",
              name,
              pool.getActiveCount(),
              pool.getQueue().size(),
              pool.getMaximumPoolSize());
          abort.rejectedExecution(runnable, pool);
        });
    return executor;
  }

  /**
   * Exceções de métodos {@code @Async void} nunca chegam ao chamador; sem este handler só apareciam
   * no log padrão do Spring, sem contexto. Métodos que retornam {@code CompletableFuture} propagam
   * a exceção pelo próprio future.
   */
  @Override
  public AsyncUncaughtExceptionHandler getAsyncUncaughtExceptionHandler() {
    return (error, method, params) ->
        log.error(
            "[Async] Exceção não tratada em {}#{}: {}",
            method.getDeclaringClass().getSimpleName(),
            method.getName(),
            error.getMessage(),
            error);
  }
}
