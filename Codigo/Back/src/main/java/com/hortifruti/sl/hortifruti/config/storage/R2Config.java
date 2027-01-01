package com.hortifruti.sl.hortifruti.config.storage;

import java.net.URI;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.core.checksums.RequestChecksumCalculation;
import software.amazon.awssdk.core.checksums.ResponseChecksumValidation;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3Configuration;

@Configuration
public class R2Config {

  @Value("${r2.access-key-id}")
  private String accessKeyId;

  @Value("${r2.secret-access-key}")
  private String secretAccessKey;

  @Value("${r2.endpoint}")
  private String endpoint;

  /**
   * Cliente S3 apontado para o Cloudflare R2.
   *
   * <p>{@code requestChecksumCalculation} e {@code responseChecksumValidation} ficam em {@code
   * WHEN_REQUIRED} de propósito. Desde o AWS SDK Java 2.30.0 o padrão é {@code WHEN_SUPPORTED}: o
   * PUT passa a ir como {@code aws-chunked} com trailer CRC32 e o GET/PUT enviam e validam
   * checksums. O R2 documenta problemas com chunked encoding nesse SDK, e o formato que ele recebe
   * em produção sempre foi o PUT simples ({@code UNSIGNED-PAYLOAD}, sem checksum). {@code
   * WHEN_REQUIRED} preserva esse formato (provado por {@code R2WireCompatibilityTest}). Só desfazer
   * após validar o formato novo contra o R2 real.
   */
  @Bean
  public S3Client r2Client() {
    return S3Client.builder()
        .endpointOverride(URI.create(endpoint))
        .region(Region.of("auto"))
        .credentialsProvider(
            StaticCredentialsProvider.create(
                AwsBasicCredentials.create(accessKeyId, secretAccessKey)))
        .serviceConfiguration(S3Configuration.builder().pathStyleAccessEnabled(true).build())
        .requestChecksumCalculation(RequestChecksumCalculation.WHEN_REQUIRED)
        .responseChecksumValidation(ResponseChecksumValidation.WHEN_REQUIRED)
        .build();
  }
}
