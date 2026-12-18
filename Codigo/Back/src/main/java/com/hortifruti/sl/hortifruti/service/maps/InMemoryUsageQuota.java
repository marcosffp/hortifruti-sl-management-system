package com.hortifruti.sl.hortifruti.service.maps;

import com.hortifruti.sl.hortifruti.exception.maps.MapsQuotaExceededException;
import io.github.bucket4j.Bandwidth;
import io.github.bucket4j.Bucket;
import io.github.bucket4j.Refill;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Cota por pessoa, em memória do processo (ver {@link UsageQuota} para o limite de escala).
 *
 * <p>Os limites por minuto são configuráveis ({@code maps.quota.*-per-minute}). Os padrões partem
 * do uso real: o autocomplete tem debounce de 300 ms no navegador (teto teórico ~200/min digitando
 * sem parar; o uso normal é de dezenas por endereço), então 60/min por pessoa acomoda um uso
 * legítimo intenso e ainda limita um script a uma fração do que faria sem cota.
 */
@Component
public class InMemoryUsageQuota implements UsageQuota {

  /** Teto de entradas vivas; acima dele, chaves novas dividem um bucket por operação. */
  static final int MAX_BUCKETS = 10_000;

  private static final Duration BUCKET_TTL = Duration.ofMinutes(10);

  private final Map<MapsOperation, Integer> perMinute;
  private final Map<String, Entry> buckets = new ConcurrentHashMap<>();

  private record Entry(Bucket bucket, AtomicReference<Instant> lastAccess) {}

  public InMemoryUsageQuota(
      @Value("${maps.quota.autocomplete-per-minute:60}") int autocomplete,
      @Value("${maps.quota.details-per-minute:30}") int details,
      @Value("${maps.quota.route-per-minute:20}") int route) {
    this.perMinute =
        Map.of(
            MapsOperation.AUTOCOMPLETE, autocomplete,
            MapsOperation.DETAILS, details,
            MapsOperation.ROUTE, route);
  }

  @Override
  public void consume(MapsOperation operation, String subject) {
    String who = (subject == null || subject.isBlank()) ? "anonimo" : subject;
    String key = operation + ":" + who;
    if (buckets.size() >= MAX_BUCKETS && !buckets.containsKey(key)) {
      key = operation + ":*";
    }
    int limit = perMinute.get(operation);
    Entry entry =
        buckets.computeIfAbsent(
            key,
            k ->
                new Entry(
                    Bucket.builder()
                        .addLimit(
                            Bandwidth.classic(limit, Refill.greedy(limit, Duration.ofMinutes(1))))
                        .build(),
                    new AtomicReference<>(Instant.now())));
    entry.lastAccess().set(Instant.now());
    if (!entry.bucket().tryConsume(1)) {
      throw new MapsQuotaExceededException();
    }
  }

  int bucketCount() {
    return buckets.size();
  }

  @Scheduled(fixedRate = 5, timeUnit = TimeUnit.MINUTES)
  void evictStale() {
    Instant cutoff = Instant.now().minus(BUCKET_TTL);
    buckets.values().removeIf(e -> e.lastAccess().get().isBefore(cutoff));
  }
}
