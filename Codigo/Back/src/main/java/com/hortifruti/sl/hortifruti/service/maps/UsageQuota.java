package com.hortifruti.sl.hortifruti.service.maps;

/**
 * Cota de uso por pessoa autenticada para operações que custam dinheiro ou dependem de terceiros.
 *
 * <p>A implementação atual ({@link InMemoryUsageQuota}) guarda o estado no processo: vale <b>por
 * instância</b>. Com mais de uma instância do backend, cada uma teria sua própria cota (a pessoa
 * ganharia N vezes o limite). Para escalar horizontalmente, troque a implementação por uma baseada
 * em armazenamento compartilhado (ex.: Bucket4j + Redis) sem alterar quem usa esta interface.
 */
public interface UsageQuota {

  /**
   * Consome 1 unidade da cota de {@code operation} para {@code subject}.
   *
   * @throws com.hortifruti.sl.hortifruti.exception.maps.MapsQuotaExceededException se esgotada
   */
  void consume(MapsOperation operation, String subject);
}
