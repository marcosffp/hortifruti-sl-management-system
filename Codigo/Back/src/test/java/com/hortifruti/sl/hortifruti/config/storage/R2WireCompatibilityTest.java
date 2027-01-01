package com.hortifruti.sl.hortifruti.config.storage;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.hortifruti.sl.hortifruti.exception.storage.StorageException;
import com.hortifruti.sl.hortifruti.service.storage.R2StorageService;
import com.hortifruti.sl.hortifruti.support.RecordingHttpsServer;
import com.hortifruti.sl.hortifruti.support.RecordingHttpsServer.Requisicao;
import com.hortifruti.sl.hortifruti.support.RecordingHttpsServer.Resposta;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.test.util.ReflectionTestUtils;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Request;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Response;

/**
 * Teste de "wire" do cliente S3 usado com o Cloudflare R2: constrói o {@code S3Client} pelo {@link
 * R2Config} REAL, aponta o endpoint para um servidor HTTPS LOCAL (certificado autoassinado, sem
 * credenciais reais e sem rede externa) e confere o que a aplicação envia e como reage às
 * respostas, pelo {@link R2StorageService} REAL.
 *
 * <p><b>Por que existe.</b> O AWS SDK Java v2 a partir da 2.30.0 passou a calcular checksums
 * (CRC32) por padrão e a enviar o corpo do PUT como {@code aws-chunked} com trailer; o R2 documenta
 * problemas com chunked encoding nesse SDK. Os demais testes do projeto mockam o {@code S3Client} e
 * não enxergam isso. Aqui se fixa o formato de requisição que o R2 recebe em produção hoje: PUT
 * simples ({@code UNSIGNED-PAYLOAD}, sem checksum nem trailer) e GET sem validação de checksum da
 * resposta.
 *
 * <p><b>Limite.</b> Prova o que o cliente envia/aceita, não que o R2 real aceita: isso exige o
 * bucket de HML (ver {@code R2HmlSmokeTest}).
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class R2WireCompatibilityTest {

  private static final String BUCKET = "bucket-teste";

  RecordingHttpsServer servidor;
  S3Client cliente;
  R2StorageService storage;

  @BeforeAll
  void iniciarServidor() throws Exception {
    servidor = RecordingHttpsServer.iniciar(Files.createTempDirectory("r2-wire"));
    servidor.confiarNoCertificado();
  }

  @AfterAll
  void encerrarServidor() {
    servidor.close();
  }

  @BeforeEach
  void setUp() {
    servidor.limpar();
    R2Config config = new R2Config();
    ReflectionTestUtils.setField(config, "accessKeyId", "AKIAFICTICIO");
    ReflectionTestUtils.setField(config, "secretAccessKey", "segredo-ficticio");
    ReflectionTestUtils.setField(config, "endpoint", servidor.endpoint());
    cliente = config.r2Client();
    storage = new R2StorageService(cliente);
    ReflectionTestUtils.setField(storage, "bucketName", BUCKET);
  }

  @AfterEach
  void fecharCliente() {
    cliente.close();
  }

  private static Resposta erroXml(int status, String codigo, String mensagem) {
    return Resposta.xml(
        status,
        "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Error><Code>"
            + codigo
            + "</Code><Message>"
            + mensagem
            + "</Message></Error>");
  }

  // ------------------------------------------------------------------------------- PUT

  @Test
  @DisplayName("PUT: corpo simples, UNSIGNED-PAYLOAD, sem checksum, sem aws-chunked e sem trailer")
  void putSimplesSemChecksum() {
    servidor.enfileirar(Resposta.de(200, ""));

    String chave =
        storage.upload(
            "conteudo".getBytes(StandardCharsets.UTF_8), "boletos/a.pdf", "application/pdf");

    assertThat(chave).isEqualTo("boletos/a.pdf");
    assertThat(servidor.requisicoes()).hasSize(1);
    Requisicao r = servidor.requisicoes().get(0);
    assertThat(r.metodo()).isEqualTo("PUT");
    assertThat(r.caminho()).isEqualTo("/" + BUCKET + "/boletos/a.pdf");
    assertThat(r.corpo()).isEqualTo("conteudo");
    assertThat(r.header("Content-Length")).isEqualTo("8");
    assertThat(r.header("Content-Type")).isEqualTo("application/pdf");
    assertThat(r.header("x-amz-content-sha256")).isEqualTo("UNSIGNED-PAYLOAD");
    assertThat(r.header("Content-Encoding")).isNull();
    assertThat(r.header("Transfer-Encoding")).isNull();
    assertThat(r.header("x-amz-decoded-content-length")).isNull();
    assertThat(r.header("x-amz-trailer")).isNull();
    assertThat(r.header("x-amz-sdk-checksum-algorithm")).isNull();
    assertThat(r.headers().keySet()).noneMatch(h -> h.toLowerCase().startsWith("x-amz-checksum-"));
  }

  @Test
  @DisplayName(
      "Assinatura SigV4 com região 'auto' e serviço s3; path-style com o bucket no caminho")
  void assinaturaERegiao() {
    servidor.enfileirar(Resposta.de(200, ""));

    storage.upload(new byte[] {1}, "x/y.bin", "application/octet-stream");

    Requisicao r = servidor.requisicoes().get(0);
    assertThat(r.header("Authorization"))
        .startsWith("AWS4-HMAC-SHA256 Credential=AKIAFICTICIO/")
        .contains("/auto/s3/aws4_request");
    assertThat(r.header("Host")).isEqualTo("localhost:" + servidor.porta());
    assertThat(r.caminho()).startsWith("/" + BUCKET + "/");
  }

  @Test
  @DisplayName("Chave com espaço e acento é codificada no caminho e continua legível pelo servidor")
  void chaveComCaracteresEspeciais() {
    servidor.enfileirar(Resposta.de(200, ""));

    storage.upload(new byte[] {1}, "notas/ação 1.xml", "application/xml");

    assertThat(servidor.requisicoes().get(0).uri())
        .isEqualTo("/" + BUCKET + "/notas/a%C3%A7%C3%A3o%201.xml");
  }

  // ------------------------------------------------------------------------------- GET

  @Test
  @DisplayName(
      "GET: lê o conteúdo inteiro; não envia modo de checksum e IGNORA checksum de resposta")
  void getSemValidacaoDeChecksum() {
    // O R2 pode devolver headers de checksum; o comportamento atual é não validá-los. Aqui o CRC32
    // devolvido está propositalmente ERRADO: com a validação padrão do SDK >= 2.30 o download
    // falharia.
    servidor.enfileirar(
        Resposta.comHeaders(
            200,
            Map.of("x-amz-checksum-crc32", "AAAAAA==", "Content-Type", "application/pdf"),
            "hello"));

    byte[] bytes = storage.download("boletos/a.pdf");

    assertThat(new String(bytes, StandardCharsets.UTF_8)).isEqualTo("hello");
    Requisicao r = servidor.requisicoes().get(0);
    assertThat(r.metodo()).isEqualTo("GET");
    assertThat(r.caminho()).isEqualTo("/" + BUCKET + "/boletos/a.pdf");
    assertThat(r.header("x-amz-content-sha256")).isEqualTo("UNSIGNED-PAYLOAD");
    assertThat(r.header("x-amz-checksum-mode")).isNull();
    assertThat(r.headers().keySet()).noneMatch(h -> h.toLowerCase().startsWith("x-amz-checksum-"));
  }

  @Test
  @DisplayName("GET de objeto inexistente (404 NoSuchKey) vira StorageException")
  void get404() {
    servidor.enfileirar(erroXml(404, "NoSuchKey", "The specified key does not exist."));

    assertThatThrownBy(() -> storage.download("nao/existe.pdf"))
        .isInstanceOf(StorageException.class)
        .hasMessage("Falha ao baixar arquivo do R2.");
  }

  @Test
  @DisplayName("GET recusado (403 AccessDenied) vira StorageException")
  void get403() {
    servidor.enfileirar(erroXml(403, "AccessDenied", "Access Denied"));

    assertThatThrownBy(() -> storage.download("x.pdf")).isInstanceOf(StorageException.class);
  }

  // ------------------------------------------------------------------------------- DELETE

  @Test
  @DisplayName("DELETE: requisição simples e 204 sem corpo")
  void delete() {
    servidor.enfileirar(Resposta.de(204, ""));

    storage.delete("boletos/a.pdf");

    Requisicao r = servidor.requisicoes().get(0);
    assertThat(r.metodo()).isEqualTo("DELETE");
    assertThat(r.caminho()).isEqualTo("/" + BUCKET + "/boletos/a.pdf");
    assertThat(r.corpo()).isEmpty();
    assertThat(r.headers().keySet()).noneMatch(h -> h.toLowerCase().startsWith("x-amz-checksum-"));
  }

  @Test
  @DisplayName("DELETE recusado (403) vira StorageException")
  void delete403() {
    servidor.enfileirar(erroXml(403, "AccessDenied", "Access Denied"));

    assertThatThrownBy(() -> storage.delete("x.pdf"))
        .isInstanceOf(StorageException.class)
        .hasMessage("Falha ao remover arquivo do R2.");
  }

  // ------------------------------------------------------------------------------- COPY (mover)

  @Test
  @DisplayName("moveToCancelled: COPY com x-amz-copy-source e depois DELETE do original")
  void moverParaCancelados() {
    servidor.enfileirar(
        Resposta.xml(
            200,
            "<?xml version=\"1.0\" encoding=\"UTF-8\"?><CopyObjectResult><ETag>\"abc\"</ETag>"
                + "<LastModified>2026-12-28T00:00:00.000Z</LastModified></CopyObjectResult>"),
        Resposta.de(204, ""));

    storage.moveToCancelled("notas/1.xml", "notas/cancelados/1.xml");

    List<Requisicao> rs = servidor.requisicoes();
    assertThat(rs).hasSize(2);
    assertThat(rs.get(0).metodo()).isEqualTo("PUT");
    assertThat(rs.get(0).caminho()).isEqualTo("/" + BUCKET + "/notas/cancelados/1.xml");
    assertThat(rs.get(0).header("x-amz-copy-source")).isEqualTo(BUCKET + "/notas/1.xml");
    assertThat(rs.get(0).header("x-amz-sdk-checksum-algorithm")).isNull();
    assertThat(rs.get(1).metodo()).isEqualTo("DELETE");
    assertThat(rs.get(1).caminho()).isEqualTo("/" + BUCKET + "/notas/1.xml");
  }

  @Test
  @DisplayName("Se o COPY falha, o original NÃO é apagado (falha de forma segura)")
  void copiaFalhaNaoApagaOriginal() {
    servidor.enfileirar(erroXml(403, "AccessDenied", "Access Denied"));

    assertThatThrownBy(() -> storage.moveToCancelled("notas/1.xml", "notas/cancelados/1.xml"))
        .isInstanceOf(StorageException.class)
        .hasMessage("Falha ao mover arquivo para cancelados no R2.");
    assertThat(servidor.requisicoes()).extracting(Requisicao::metodo).doesNotContain("DELETE");
  }

  // ------------------------------------------------------------------------------- LIST

  @Test
  @DisplayName("listObjectsV2 (usado pela limpeza de órfãos): query list-type=2 e prefixo")
  void listar() {
    servidor.enfileirar(
        Resposta.xml(
            200,
            "<?xml version=\"1.0\" encoding=\"UTF-8\"?><ListBucketResult><Name>bucket-teste</Name>"
                + "<IsTruncated>false</IsTruncated><Contents><Key>notas/1.xml</Key><Size>10</Size>"
                + "</Contents></ListBucketResult>"));

    ListObjectsV2Response resp =
        cliente.listObjectsV2(
            ListObjectsV2Request.builder().bucket(BUCKET).prefix("notas/").build());

    assertThat(resp.contents()).extracting("key").containsExactly("notas/1.xml");
    Requisicao r = servidor.requisicoes().get(0);
    assertThat(r.metodo()).isEqualTo("GET");
    assertThat(r.caminho()).isEqualTo("/" + BUCKET);
    assertThat(r.uri()).contains("list-type=2").contains("prefix=notas%2F");
  }

  // ------------------------------------------------------------------------------- erros

  @Test
  @DisplayName("PUT recusado (403 AccessDenied) vira StorageException, sem retry")
  void put403() {
    servidor.enfileirar(erroXml(403, "AccessDenied", "Access Denied"));

    assertThatThrownBy(() -> storage.upload(new byte[] {1}, "a.pdf", "application/pdf"))
        .isInstanceOf(StorageException.class)
        .hasMessage("Falha ao enviar arquivo para o R2.");
    assertThat(servidor.requisicoes()).hasSize(1);
  }

  @Test
  @DisplayName(
      "PUT: o SDK >= 2.30 NÃO confere mais o ETag da resposta com o MD5 do corpo (mudança conhecida)")
  void putNaoConfereMaisEtagComMd5() {
    // No AWS SDK 2.29.52 uma resposta com ETag diferente do MD5 enviado virava erro de integridade
    // (StorageException). A partir da 2.30 a conferência passou a ser por checksum, desligado aqui
    // (WHEN_REQUIRED), então esse ETag divergente é aceito. Impacto prático baixo: a transferência
    // é
    // por TLS e o R2 devolve o ETag correto. Documentado em docs/etapa-3-... e no PR.
    servidor.padrao(
        r -> Resposta.comHeaders(200, Map.of("ETag", "\"00000000000000000000000000000000\""), ""));

    String chave =
        storage.upload("conteudo".getBytes(StandardCharsets.UTF_8), "a.pdf", "application/pdf");

    assertThat(chave).isEqualTo("a.pdf");
    assertThat(servidor.requisicoes()).hasSize(1);
  }

  @Test
  @DisplayName("Servidor indisponível (conexão recusada) vira StorageException")
  void conexaoRecusada() throws Exception {
    R2Config config = new R2Config();
    ReflectionTestUtils.setField(config, "accessKeyId", "k");
    ReflectionTestUtils.setField(config, "secretAccessKey", "s");
    ReflectionTestUtils.setField(config, "endpoint", "https://localhost:1");
    try (S3Client semServidor = config.r2Client()) {
      R2StorageService isolado = new R2StorageService(semServidor);
      ReflectionTestUtils.setField(isolado, "bucketName", BUCKET);

      assertThatThrownBy(() -> isolado.delete("x.pdf")).isInstanceOf(StorageException.class);
    }
  }
}
