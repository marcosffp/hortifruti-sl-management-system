package com.hortifruti.sl.hortifruti.config.storage;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.hortifruti.sl.hortifruti.exception.storage.StorageException;
import com.hortifruti.sl.hortifruti.service.storage.R2StorageService;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Random;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.test.util.ReflectionTestUtils;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Request;

/**
 * Teste de fumaça do R2 REAL de HOMOLOGAÇÃO, usando o {@link R2Config} da aplicação. Fica DESLIGADO
 * por padrão e só roda quando {@code R2_HML_SMOKE=true}; no CI e em {@code mvn verify} é ignorado.
 *
 * <p><b>Como executar</b> (a partir de {@code Codigo/Back}, com credenciais e bucket de HML — nunca
 * os de produção):
 *
 * <pre>
 * R2_HML_SMOKE=true \
 * R2_ENDPOINT=https://&lt;account-id&gt;.r2.cloudflarestorage.com \
 * HML_R2_ACCESS_KEY_ID=... HML_R2_SECRET_ACCESS_KEY=... HML_R2_BUCKET_NAME=... \
 * ./mvnw -B test -Dtest=R2HmlSmokeTest
 * </pre>
 *
 * <p><b>Segurança.</b> Recusa rodar se o nome do bucket contiver "prod". Grava e apaga somente
 * objetos sob o prefixo exclusivo {@code etapa3-smoke/<uuid>/}, e limpa o que criou ao final. Não
 * lista nem altera nenhum outro objeto do bucket.
 *
 * <p>Valida, contra o R2 real: PUT pequeno e grande (5 MiB), GET com integridade (SHA-256), COPY,
 * LIST por prefixo, DELETE e erro de objeto inexistente.
 */
@EnabledIfEnvironmentVariable(named = "R2_HML_SMOKE", matches = "true")
class R2HmlSmokeTest {

  private final String prefixo = "etapa3-smoke/" + UUID.randomUUID() + "/";
  private S3Client cliente;
  private R2StorageService storage;
  private String bucket;

  @BeforeEach
  void setUp() {
    bucket = env("HML_R2_BUCKET_NAME");
    assumeTrue(
        !bucket.toLowerCase().contains("prod"),
        "Recusado: o bucket parece ser de produção (" + bucket + ")");
    R2Config config = new R2Config();
    ReflectionTestUtils.setField(config, "accessKeyId", env("HML_R2_ACCESS_KEY_ID"));
    ReflectionTestUtils.setField(config, "secretAccessKey", env("HML_R2_SECRET_ACCESS_KEY"));
    ReflectionTestUtils.setField(config, "endpoint", env("R2_ENDPOINT"));
    cliente = config.r2Client();
    storage = new R2StorageService(cliente);
    ReflectionTestUtils.setField(storage, "bucketName", bucket);
  }

  @AfterEach
  void limpar() {
    if (cliente == null) {
      return;
    }
    cliente
        .listObjectsV2(ListObjectsV2Request.builder().bucket(bucket).prefix(prefixo).build())
        .contents()
        .forEach(o -> storage.delete(o.key()));
    cliente.close();
  }

  private static String env(String nome) {
    String v = System.getenv(nome);
    assumeTrue(v != null && !v.isBlank(), "variável de ambiente ausente: " + nome);
    return v;
  }

  private static String sha256(byte[] bytes) throws Exception {
    return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
  }

  @Test
  @DisplayName("PUT/GET/COPY/LIST/DELETE no R2 de HML preservam o conteúdo e a integridade")
  void ciclo() throws Exception {
    byte[] pequeno =
        "conteudo de teste etapa 3 — ação/é".getBytes(java.nio.charset.StandardCharsets.UTF_8);
    byte[] grande = new byte[5 * 1024 * 1024];
    new Random(42).nextBytes(grande);

    storage.upload(pequeno, prefixo + "pequeno.txt", "text/plain");
    storage.upload(grande, prefixo + "grande.bin", "application/octet-stream");

    assertThat(sha256(storage.download(prefixo + "pequeno.txt"))).isEqualTo(sha256(pequeno));
    assertThat(sha256(storage.download(prefixo + "grande.bin"))).isEqualTo(sha256(grande));

    storage.moveToCancelled(prefixo + "pequeno.txt", prefixo + "cancelados/pequeno.txt");
    assertThat(sha256(storage.download(prefixo + "cancelados/pequeno.txt")))
        .isEqualTo(sha256(pequeno));
    assertThatThrownBy(() -> storage.download(prefixo + "pequeno.txt"))
        .isInstanceOf(StorageException.class);

    var listagem =
        cliente.listObjectsV2(
            ListObjectsV2Request.builder().bucket(bucket).prefix(prefixo).build());
    assertThat(listagem.contents())
        .extracting("key")
        .containsExactlyInAnyOrder(prefixo + "grande.bin", prefixo + "cancelados/pequeno.txt");

    storage.delete(prefixo + "grande.bin");
    storage.delete(prefixo + "cancelados/pequeno.txt");
    assertThatThrownBy(() -> storage.download(prefixo + "grande.bin"))
        .isInstanceOf(StorageException.class);
  }
}
