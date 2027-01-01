package com.hortifruti.sl.hortifruti.support;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * PKI FICTÍCIA para testes de TLS/mTLS: gera, na hora e em diretório temporário, com {@code
 * keytool}, uma autoridade certificadora (AC) de teste e certificados de curta duração. Nenhum
 * certificado real é usado e nenhuma chave sai do diretório informado. Todos os repositórios usam a
 * senha {@link #SENHA}.
 *
 * <ul>
 *   <li>{@link #servidor}: chave + certificado autoassinado de {@code CN=localhost} (SAN
 *       localhost/127.0.0.1);
 *   <li>{@link #clienteValido} e {@link #clienteExpirado}: PFX de cliente emitidos pela AC de teste
 *       (o segundo com validade encerrada em 2020 — a validade só é conferida porque o certificado
 *       não é a própria âncora de confiança);
 *   <li>{@link #clienteIntruso}: PFX autoassinado que o servidor NÃO confia;
 *   <li>{@link #confiancaDoCliente}: só o certificado do servidor (o que o cliente deve confiar);
 *   <li>{@link #confiancaDoServidor}: só a AC de teste (o que o servidor aceita como cliente);
 *   <li>{@link #confiancaOutra}: um certificado qualquer, para simular "servidor não confiável".
 * </ul>
 */
public final class TestPki {

  public static final String SENHA = "changeit";

  public final Path servidor;
  public final Path clienteValido;
  public final Path clienteIntruso;
  public final Path clienteExpirado;
  public final Path confiancaDoCliente;
  public final Path confiancaDoServidor;
  public final Path confiancaOutra;
  private final Path ac;
  private final Path acCer;

  private TestPki(Path dir) throws IOException, InterruptedException {
    servidor = dir.resolve("servidor.p12");
    clienteValido = dir.resolve("cliente-valido.p12");
    clienteIntruso = dir.resolve("cliente-intruso.p12");
    clienteExpirado = dir.resolve("cliente-expirado.p12");
    confiancaDoCliente = dir.resolve("confianca-do-cliente.p12");
    confiancaDoServidor = dir.resolve("confianca-do-servidor.p12");
    confiancaOutra = dir.resolve("confianca-outra.p12");
    ac = dir.resolve("ac.p12");
    acCer = dir.resolve("ac.cer");

    par(ac, "ac", "CN=ac-de-teste", "2", List.of("-ext", "bc:c"));
    keytool(
        List.of(
            "-exportcert",
            "-alias",
            "ac",
            "-keystore",
            ac.toString(),
            "-storepass",
            SENHA,
            "-file",
            acCer.toString()));

    par(
        servidor,
        "servidor",
        "CN=localhost",
        "2",
        List.of("-ext", "SAN=dns:localhost,ip:127.0.0.1"));
    par(clienteIntruso, "cliente", "CN=cliente-intruso", "2", List.of());
    emitidoPelaAc(clienteValido, "CN=cliente-valido", "2", null);
    emitidoPelaAc(clienteExpirado, "CN=cliente-expirado", "30", "2020/01/01 00:00:00");

    confiar(confiancaDoCliente, servidor, "servidor", "servidor");
    importarCer(confiancaDoServidor, acCer, "ac");
    confiar(confiancaOutra, clienteIntruso, "cliente", "intruso");
  }

  public static TestPki gerar(Path dir) throws IOException, InterruptedException {
    return new TestPki(dir);
  }

  private static void par(Path ks, String alias, String dn, String dias, List<String> extra)
      throws IOException, InterruptedException {
    List<String> cmd =
        new ArrayList<>(
            List.of(
                "-genkeypair",
                "-alias",
                alias,
                "-keyalg",
                "RSA",
                "-keysize",
                "2048",
                "-storetype",
                "PKCS12",
                "-keystore",
                ks.toString(),
                "-storepass",
                SENHA,
                "-keypass",
                SENHA,
                "-dname",
                dn,
                "-validity",
                dias));
    cmd.addAll(extra);
    keytool(cmd);
  }

  /**
   * Cria o par de chaves do cliente, faz a AC assinar o CSR e monta o PFX com a cadeia completa.
   */
  private void emitidoPelaAc(Path pfx, String dn, String dias, String inicio)
      throws IOException, InterruptedException {
    par(pfx, "cliente", dn, "2", List.of());
    Path csr = pfx.resolveSibling(pfx.getFileName() + ".csr");
    Path crt = pfx.resolveSibling(pfx.getFileName() + ".crt");
    keytool(
        List.of(
            "-certreq",
            "-alias",
            "cliente",
            "-keystore",
            pfx.toString(),
            "-storepass",
            SENHA,
            "-file",
            csr.toString()));
    List<String> assinar =
        new ArrayList<>(
            List.of(
                "-gencert",
                "-alias",
                "ac",
                "-keystore",
                ac.toString(),
                "-storepass",
                SENHA,
                "-keypass",
                SENHA,
                "-infile",
                csr.toString(),
                "-outfile",
                crt.toString(),
                "-rfc",
                "-validity",
                dias));
    if (inicio != null) {
      assinar.addAll(List.of("-startdate", inicio));
    }
    keytool(assinar);
    importarCer(pfx, acCer, "ac");
    keytool(
        List.of(
            "-importcert",
            "-noprompt",
            "-alias",
            "cliente",
            "-file",
            crt.toString(),
            "-keystore",
            pfx.toString(),
            "-storepass",
            SENHA,
            "-keypass",
            SENHA));
  }

  /**
   * Exporta o certificado de {@code origem} e o importa em {@code destino} (criando-o se preciso).
   */
  private static void confiar(Path destino, Path origem, String aliasOrigem, String aliasDestino)
      throws IOException, InterruptedException {
    Path cer = destino.resolveSibling(origem.getFileName() + "." + aliasOrigem + ".cer");
    keytool(
        List.of(
            "-exportcert",
            "-alias",
            aliasOrigem,
            "-keystore",
            origem.toString(),
            "-storepass",
            SENHA,
            "-file",
            cer.toString()));
    importarCer(destino, cer, aliasDestino);
  }

  private static void importarCer(Path destino, Path cer, String alias)
      throws IOException, InterruptedException {
    keytool(
        List.of(
            "-importcert",
            "-noprompt",
            "-alias",
            alias,
            "-file",
            cer.toString(),
            "-keystore",
            destino.toString(),
            "-storetype",
            "PKCS12",
            "-storepass",
            SENHA));
  }

  private static void keytool(List<String> args) throws IOException, InterruptedException {
    List<String> cmd = new ArrayList<>();
    cmd.add(Path.of(System.getProperty("java.home"), "bin", "keytool").toString());
    cmd.addAll(args);
    Process p = new ProcessBuilder(cmd).redirectErrorStream(true).start();
    String saida = new String(p.getInputStream().readAllBytes());
    if (p.waitFor() != 0) {
      throw new IOException("keytool falhou: " + String.join(" ", args) + "\n" + saida);
    }
  }
}
