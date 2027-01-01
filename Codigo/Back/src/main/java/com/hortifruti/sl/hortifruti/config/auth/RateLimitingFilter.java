package com.hortifruti.sl.hortifruti.config.auth;

import io.github.bucket4j.Bandwidth;
import io.github.bucket4j.Bucket;
import io.github.bucket4j.Refill;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Estado do rate limit vive em {@link ConcurrentHashMap} local ao processo — limitação aceita de
 * deploy single-instance. Se o serviço vier a ser escalado horizontalmente, o limite passa a valer
 * por instância (um cliente distribuído entre N instâncias efetivamente ganha N× a cota), não
 * globalmente; corrigir isso exigiria um backend compartilhado (ex.: Redis).
 */
@Slf4j
@Component
public class RateLimitingFilter extends OncePerRequestFilter {

  private static final Bandwidth LIMITE_PADRAO =
      Bandwidth.classic(10, Refill.greedy(10, Duration.ofMinutes(1)));

  /**
   * {@code /pareamento/confirmar} é o único endpoint público novo da feature de dispositivo
   * vinculado — sem cookie nem token, só o código de 6 dígitos de vida curta o protege (ver
   * DispositivoVinculadoService) — então recebe um limite bem mais apertado que o padrão de 10/min,
   * pra dificultar força bruta do código.
   *
   * <p>{@code /auth/refresh} recebe um limite mais generoso que o padrão: é chamado de forma
   * reativa por múltiplas abas/dispositivos do mesmo usuário atrás do mesmo IP (rede residencial,
   * NAT de escritório) sempre que o access token expira, além do refresh silencioso periódico do
   * front — um pico legítimo de várias sessões renovando perto do mesmo instante não pode esbarrar
   * no limite genérico e transformar uma renovação de sessão válida em 429. Login (força bruta de
   * credencial) já tem proteção própria e mais forte em {@code service.user.LoginProtectionService}
   * (lockout progressivo por conta/IP), então não precisa de bucket dedicado aqui.
   */
  private static final Map<String, Bandwidth> LIMITES_POR_ENDPOINT =
      Map.of(
          "/api/dispositivos/pareamento/confirmar",
          Bandwidth.classic(5, Refill.greedy(5, Duration.ofMinutes(1))),
          "/auth/refresh",
          Bandwidth.classic(30, Refill.greedy(30, Duration.ofMinutes(1))),
          // Consultas de mapas: o limite POR PESSOA autenticada é de MapsService/UsageQuota. Estes
          // são só o teto por IP (rede/NAT compartilhado), acima do uso legítimo de um escritório
          // inteiro e abaixo de uma varredura automatizada sem login.
          "/maps/places/autocomplete",
          Bandwidth.classic(240, Refill.greedy(240, Duration.ofMinutes(1))),
          "/maps/places/details",
          Bandwidth.classic(120, Refill.greedy(120, Duration.ofMinutes(1))),
          "/maps/route",
          Bandwidth.classic(60, Refill.greedy(60, Duration.ofMinutes(1))));

  /**
   * TTL bem acima da maior janela de refill (1 min) — uma entrada só é descartada quando já está
   * ociosa havia tempo suficiente para o bucket ter voltado a ficar cheio de qualquer forma, então
   * recriá-la do zero na próxima requisição não relaxa o limite de ninguém.
   */
  private static final Duration BUCKET_TTL = Duration.ofMinutes(10);

  /**
   * Teto de buckets vivos. A chave inclui a URI, então sem teto um cliente que varie o caminho a
   * cada requisição criaria um bucket por requisição até o TTL vencer. Acima do teto, chaves novas
   * caem num bucket único do IP ({@code ip:*}, mesmo limite padrão): o IP que abusa fica limitado
   * no total e a memória não cresce; quem já tem bucket não é afetado.
   */
  static final int MAX_BUCKETS = 20_000;

  private final Map<String, BucketEntry> buckets = new ConcurrentHashMap<>();

  int bucketCount() {
    return buckets.size();
  }

  private record BucketEntry(Bucket bucket, AtomicReference<Instant> lastAccess) {
    static BucketEntry of(Bucket bucket) {
      return new BucketEntry(bucket, new AtomicReference<>(Instant.now()));
    }
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
      throws ServletException, IOException {
    String clientIp = HttpRequestUtils.resolveClientIp(request);
    String uri = request.getRequestURI();
    boolean overflow = buckets.size() >= MAX_BUCKETS && !buckets.containsKey(clientIp + ":" + uri);
    // Overflow: bucket único do IP (ver MAX_BUCKETS), com o limite padrão.
    String endpoint = overflow ? "*" : uri;
    String key = clientIp + ":" + endpoint;

    BucketEntry entry =
        buckets.computeIfAbsent(key, k -> BucketEntry.of(createNewBucket(endpoint)));
    entry.lastAccess().set(Instant.now());

    if (entry.bucket().tryConsume(1)) {
      filterChain.doFilter(request, response);
    } else {
      response.setHeader("Retry-After", "60");
      SecurityErrorResponses.write(
          request,
          response,
          429,
          "Muitas Requisições",
          "Muitas requisições para este endpoint. Tente novamente em instantes.");
    }
  }

  private Bucket createNewBucket(String endpoint) {
    Bandwidth limit = LIMITES_POR_ENDPOINT.getOrDefault(endpoint, LIMITE_PADRAO);
    return Bucket.builder().addLimit(limit).build();
  }

  @Scheduled(fixedRate = 5, timeUnit = TimeUnit.MINUTES)
  void evictStaleBuckets() {
    Instant cutoff = Instant.now().minus(BUCKET_TTL);
    int before = buckets.size();
    buckets.values().removeIf(entry -> entry.lastAccess().get().isBefore(cutoff));
    int removed = before - buckets.size();
    if (removed > 0) {
      log.debug("Removidos {} buckets de rate limit ociosos por mais de {}", removed, BUCKET_TTL);
    }
  }
}
