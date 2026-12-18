package com.hortifruti.sl.hortifruti.service.scheduler;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.math.BigDecimal;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * Consulta o tamanho atual do banco e o compara com o limite configurado — sem depender de nada de
 * notificação/e-mail.
 */
@Service
public class DatabaseStorageMonitorService {

  @PersistenceContext private EntityManager entityManager;

  /**
   * Limites configuráveis ({@code database.storage.max-mb}, {@code
   * database.storage.threshold-percent}); os padrões são os valores que estavam fixos aqui, então
   * nada muda sem configuração explícita.
   */
  @Value("${database.storage.max-mb:1024}")
  private BigDecimal maxStorageMb = new BigDecimal("1024");

  @Value("${database.storage.threshold-percent:80}")
  private BigDecimal thresholdPercentage = new BigDecimal("80");

  public BigDecimal getDatabaseSizeInMB() {
    String query =
        "SELECT ROUND(SUM(data_length + index_length) / 1024 / 1024, 2) AS size_in_mb "
            + "FROM information_schema.tables "
            + "WHERE table_schema = DATABASE()";

    var result = entityManager.createNativeQuery(query).getResultList();
    if (!result.isEmpty() && result.get(0) != null) {
      return new BigDecimal(result.get(0).toString());
    }
    return BigDecimal.ZERO;
  }

  public BigDecimal getMaxStorageInMB() {
    return maxStorageMb;
  }

  public BigDecimal getThresholdSizeInMB() {
    return maxStorageMb.multiply(thresholdPercentage).divide(new BigDecimal("100"));
  }

  public boolean isDatabaseOverThreshold() {
    return getDatabaseSizeInMB().compareTo(getThresholdSizeInMB()) >= 0;
  }
}
