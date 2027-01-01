package com.hortifruti.sl.hortifruti.support;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/**
 * Compara o desfecho observado de cada cenário da B0 com o registrado em {@code
 * b0/caracterizacao.tsv} (chave TAB desfecho). O arquivo é a fotografia do comportamento ATUAL
 * (antes do RestClient; as linhas já migradas refletem as mensagens do RestClient) que a migração
 * precisa reproduzir: mudou o texto, mudou o comportamento — revise a diferença, não regrave às
 * cegas.
 */
public final class Caracterizacao {

  private static final Map<String, String> ESPERADO = carregar();

  private Caracterizacao() {}

  private static Map<String, String> carregar() {
    Map<String, String> m = new HashMap<>();
    try (InputStream in = Caracterizacao.class.getResourceAsStream("/b0/caracterizacao.tsv")) {
      if (in != null) {
        for (String linha : new String(in.readAllBytes(), StandardCharsets.UTF_8).split("\n")) {
          int tab = linha.indexOf('\t');
          if (tab > 0) {
            m.put(linha.substring(0, tab), linha.substring(tab + 1));
          }
        }
      }
    } catch (IOException e) {
      throw new IllegalStateException(e);
    }
    return m;
  }

  public static void conferir(String chave, String bruto) {
    String observado = bruto.replace("\n", "\\n"); // uma linha por cenário no arquivo
    if (System.getProperty("b0.descobrir") != null) {
      System.out.println("B0\t" + chave + "\t" + observado);
      return;
    }
    assertThat(ESPERADO).as("cenário registrado: " + chave).containsKey(chave);
    assertThat(observado).as(chave).isEqualTo(ESPERADO.get(chave));
  }
}
