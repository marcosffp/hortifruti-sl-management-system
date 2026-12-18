package com.hortifruti.sl.hortifruti.support;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.util.Base64;
import java.util.Map;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.springframework.boot.context.TypeExcludeFilter;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.type.classreading.MetadataReader;
import org.springframework.core.type.classreading.MetadataReaderFactory;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.testcontainers.mysql.MySQLContainer;

/**
 * Ambiente "como em produção" para testes que sobem a aplicação INTEIRA: esquema real de produção
 * (V27) + baseline do Flyway + perfil {@code prod} com segredos/URLs FICTÍCIOS e PFX gerado na
 * hora. Nenhuma integração externa é acionável (todas as URLs são {@code .invalid}). Extraído de
 * {@code ApplicationStartupTest} para ser compartilhado com o teste ponta a ponta de autenticação.
 */
public final class ProductionLikeEnvironment {

  private static final Path SCHEMA_PRODUCAO =
      Path.of("docs", "banco-de-dados", "schema-producao-2026-12-15.sql");

  /** Senha fictícia do administrador inicial, só para o contexto de teste subir. */
  public static final String SENHA_ADMIN_INICIAL = "Ficticia#Admin1";

  private ProductionLikeEnvironment() {}

  /**
   * O component scan da aplicação também enxergaria as {@code @Configuration} aninhadas dos outros
   * testes (p.ex. {@code MysqlIntegrationSupport.Config}). Aqui só entra código de {@code
   * target/classes}, exatamente como em produção.
   */
  public static class SemClassesDeTeste extends TypeExcludeFilter {
    @Override
    public boolean match(MetadataReader reader, MetadataReaderFactory factory) throws IOException {
      return reader.getResource().getURL().getPath().contains("/test-classes/");
    }

    @Override
    public boolean equals(Object o) {
      return o instanceof SemClassesDeTeste;
    }

    @Override
    public int hashCode() {
      return SemClassesDeTeste.class.hashCode();
    }
  }

  public static void registrar(DynamicPropertyRegistry registry, MySQLContainer mysql)
      throws Exception {
    prepararBancoComoEmProducao(mysql);
    Path tmp = Files.createTempDirectory("hf-startup");

    registry.add("spring.datasource.url", mysql::getJdbcUrl);
    registry.add("spring.datasource.username", mysql::getUsername);
    registry.add("spring.datasource.password", mysql::getPassword);

    String pfx = gerarPfxFicticio(tmp);
    String base64Pfx = Base64.getEncoder().encodeToString(Files.readAllBytes(Path.of(pfx)));
    Map<String, String> fake =
        Map.ofEntries(
            Map.entry("SPRING_PROFILES_ACTIVE", "prod"),
            // Senha FICTÍCIA do admin inicial; propriedade (não variável) porque este mapa não é o
            // SystemEnvironmentPropertySource — o mapeamento da variável é provado em
            // AdminBootstrapPasswordTest.
            Map.entry("bootstrap.admin.password", SENHA_ADMIN_INICIAL),
            Map.entry("FRONTEND_URL", "http://localhost:5173"),
            Map.entry("BACKEND_URL", "http://localhost:8080"),
            Map.entry("PROD_JWT_SECRET", "segredo-ficticio-para-teste-de-inicializacao-0123456789"),
            Map.entry("CREDENTIALS_GOOGLE", "x"),
            Map.entry(
                "GOOGLE_DRIVE_CREDENTIALS",
                Base64.getEncoder().encodeToString("{}".getBytes(StandardCharsets.UTF_8))),
            Map.entry(
                "GOOGLE_TOKENS_ENCRYPTION_KEY", Base64.getEncoder().encodeToString(new byte[32])),
            Map.entry("SICOOB_CLIENT_ID", "x"),
            Map.entry("SICOOB_API_URL", "https://sicoob.invalid"),
            Map.entry("SICOOB_AUTH_URL", "https://sicoob.invalid/auth"),
            Map.entry("SICOOB_SCOPE", "x"),
            Map.entry("SICOOB_NUM_CLIENTE", "1"),
            Map.entry("SICOOB_NUM_CONTA_CORRENTE", "1"),
            Map.entry("DOCUMENT_PFX", base64Pfx),
            Map.entry("PASSWORD_PFX", "changeit"),
            Map.entry("API_TOKEN", "x"),
            Map.entry("API_URL", "https://openweather.invalid"),
            Map.entry("FOCUS_NFE_CNPJ_EMITENTE", "00000000000000"),
            Map.entry("COMPANY_NAME", "Empresa Ficticia"),
            Map.entry("COMPANY_STATE_REGISTRATION", "0"),
            Map.entry("COMPANY_CNPJ", "00000000000000"),
            Map.entry("ULTRAMSG_TOKEN", "x"),
            Map.entry("ULTRAMSG_INSTANCE_ID", "x"),
            Map.entry("ACCOUNTING_EMAIL", "contabil@example.invalid"),
            Map.entry("ACCOUNTING_WHATSAPP", "0"),
            Map.entry("OVERDUE_NOTIFICATION_EMAILS", "gestor@example.invalid"),
            Map.entry("R2_ACCOUNT_ID", "x"),
            Map.entry("R2_ENDPOINT", "https://r2.invalid"),
            Map.entry("PROD_FOCUS_NFE_TOKEN", "x"),
            Map.entry("PROD_FOCUS_NFE_API_URL", "https://focus.invalid"),
            Map.entry("PROD_R2_ACCESS_KEY_ID", "x"),
            Map.entry("PROD_R2_SECRET_ACCESS_KEY", "x"),
            Map.entry("PROD_R2_BUCKET_NAME", "bucket-ficticio"),
            Map.entry("PROD_BB_AMBIENT", "producao"),
            Map.entry("PROD_BB_APP_KEY", "x"),
            Map.entry("PROD_BB_BASIC", "x"),
            Map.entry("PROD_BB_AGENCIA", "1"),
            Map.entry("PROD_BB_CONTA", "1"),
            // Diretórios temporários: não escrever em ./temp do projeto
            Map.entry("pfx.temp.directory", tmp.resolve("cert").toString()),
            Map.entry("pem.temp.directory", tmp.resolve("cert/bb_upload").toString()),
            Map.entry("google.temp.directory", tmp.resolve("google").toString()),
            Map.entry("temp.directory", tmp.resolve("notifications").toString()),
            Map.entry("nota.upload.temp-directory", tmp.resolve("notas").toString()));
    fake.forEach((k, v) -> registry.add(k, () -> v));
  }

  /** Carrega o esquema real de produção (V27) e marca a baseline 27 — estado do deploy real. */
  private static void prepararBancoComoEmProducao(MySQLContainer mysql) throws Exception {
    DataSource ds =
        org.springframework.boot.jdbc.DataSourceBuilder.create()
            .url(mysql.getJdbcUrl())
            .username(mysql.getUsername())
            .password(mysql.getPassword())
            .build();
    try (Connection c = ds.getConnection()) {
      // O dump está em ordem alfabética e tem FKs para tabelas ainda não criadas (padrão do
      // mysqldump): a verificação de FK só é suspensa durante o carregamento DESTA conexão.
      try (var st = c.createStatement()) {
        st.execute("SET FOREIGN_KEY_CHECKS=0");
      }
      ScriptUtils.executeSqlScript(c, new FileSystemResource(SCHEMA_PRODUCAO));
      try (var st = c.createStatement()) {
        st.execute("SET FOREIGN_KEY_CHECKS=1");
        // O dump traz flyway_schema_history VAZIA (só a definição); o Flyway recusa baselinar uma
        // tabela de histórico existente e vazia. Descartá-la e deixar o Flyway recriá-la com o
        // baseline reproduz o estado do histórico de produção sem tocar nas migrations.
        st.execute("DROP TABLE flyway_schema_history");
      }
    }
    Flyway.configure()
        .dataSource(ds)
        .locations("classpath:db/migration")
        .baselineVersion("27")
        .baselineDescription("Estado de produção em 15/12/2026 (V1..V27)")
        .load()
        .baseline();
  }

  private static String gerarPfxFicticio(Path dir) throws IOException, InterruptedException {
    Path f = dir.resolve("fake.p12");
    String keytool = Path.of(System.getProperty("java.home"), "bin", "keytool").toString();
    Process p =
        new ProcessBuilder(
                keytool,
                "-genkeypair",
                "-alias",
                "t",
                "-keyalg",
                "RSA",
                "-keysize",
                "2048",
                "-storetype",
                "PKCS12",
                "-keystore",
                f.toString(),
                "-storepass",
                "changeit",
                "-keypass",
                "changeit",
                "-dname",
                "CN=teste-ficticio",
                "-validity",
                "2")
            .redirectErrorStream(true)
            .start();
    p.getInputStream().readAllBytes();
    assertThat(p.waitFor()).as("keytool gerou o PFX fictício").isZero();
    return f.toString();
  }
}
