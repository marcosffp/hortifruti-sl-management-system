package com.hortifruti.sl.hortifruti.config;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.CommandLineRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/**
 * Decodifica, na subida, os segredos Base64 vindos de variáveis de ambiente (credenciais do Google
 * Drive, certificado PFX e chave PEM) para arquivos temporários. É infraestrutura de inicialização,
 * sem regra de negócio; antes fazia parte de {@code UserInitializer}.
 *
 * <p>Roda com {@code @Order(0)}, antes de {@code service.bootstrap.InitialDataInitializer}
 * ({@code @Order(1)}) e de {@code FiscalProductInitializer} ({@code @Order(2)}): a ordem relativa
 * original (decodificar primeiro) é preservada. Falhas são registradas e não impedem a subida.
 */
@Component
@RequiredArgsConstructor
@Slf4j
@Order(0)
public class Base64FilesInitializer implements CommandLineRunner {

  private final Base64FileDecoder base64FileDecoder;

  @Override
  public void run(String... args) {
    try {
      log.info("Decodificando arquivos Base64...");
      base64FileDecoder.decodeGoogleDriveCredentials();
      base64FileDecoder.decodePfx();
      base64FileDecoder.decodePem();
      log.info("Arquivos Base64 decodificados com sucesso!");
    } catch (Exception e) {
      log.error("Erro ao decodificar arquivos Base64: ", e);
    }
  }
}
