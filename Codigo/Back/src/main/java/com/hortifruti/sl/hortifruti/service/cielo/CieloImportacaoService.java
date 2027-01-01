package com.hortifruti.sl.hortifruti.service.cielo;

import com.hortifruti.sl.hortifruti.dto.cielo.CieloErro;
import com.hortifruti.sl.hortifruti.dto.cielo.CieloImportacaoResponse;
import com.hortifruti.sl.hortifruti.exception.cielo.CieloEnvioEmAndamentoException;
import com.hortifruti.sl.hortifruti.exception.cielo.CieloErrosException;
import com.hortifruti.sl.hortifruti.exception.cielo.CieloPrecisaConfirmarException;
import com.hortifruti.sl.hortifruti.model.cielo.CieloCarga;
import com.hortifruti.sl.hortifruti.repository.cielo.CieloCargaRepository;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.locks.ReentrantLock;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * Orquestra o envio (seção 6): trava, lê, valida, consolida e calcula TUDO em memória; só no fim,
 * com tudo validado, chama a gravação atômica. Erro em qualquer passo anterior não toca no banco.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CieloImportacaoService {

  public static final int MAX_ARQUIVOS = 10;
  private static final Duration TEMPO_MAXIMO = Duration.ofSeconds(30);
  private static final DateTimeFormatter DD_MM = DateTimeFormatter.ofPattern("dd/MM");

  /** Um envio por vez (deploy single-instance, como o rate limit). */
  private final ReentrantLock trava = new ReentrantLock();

  private final CieloArquivoParser parser;
  private final CieloProcessador processador;
  private final CieloPersistenciaService persistencia;
  private final CieloCargaRepository cargaRepository;
  private final CieloRelogio relogio;

  /** Arquivo recebido; o conteúdo nunca é guardado nem logado. */
  public record ArquivoEnviado(String nome, byte[] bytes) {}

  public CieloImportacaoResponse importar(
      List<ArquivoEnviado> arquivos, boolean confirmarSubstituicao, String usuario) {
    if (!trava.tryLock()) {
      throw new CieloEnvioEmAndamentoException();
    }
    long inicio = System.nanoTime();
    LocalDateTime agora = relogio.agora();
    String arquivosJson = "[]";
    String estabelecimento = "-";
    try {
      List<CieloErro> erros = new ArrayList<>();
      if (arquivos == null || arquivos.isEmpty()) {
        erros.add(new CieloErro("E10", "Escolha pelo menos um arquivo."));
      } else if (arquivos.size() > MAX_ARQUIVOS) {
        erros.add(
            new CieloErro("E10", "Envie no máximo " + MAX_ARQUIVOS + " arquivos de uma vez."));
      }
      if (!erros.isEmpty()) {
        throw new CieloErrosException(erros);
      }

      List<CieloArquivoLido> lidos = new ArrayList<>();
      List<Map<String, Object>> auditoria = new ArrayList<>();
      for (ArquivoEnviado a : arquivos) {
        String nome = nomeSeguro(a.nome());
        if (!nome.toLowerCase(Locale.ROOT).endsWith(".csv")) {
          erros.add(new CieloErro("E02", "O arquivo \"" + nome + "\" não é um .csv."));
          continue;
        }
        if (a.bytes().length > CieloArquivoParser.MAX_BYTES) {
          erros.add(new CieloErro("E10", "O arquivo \"" + nome + "\" passa de 10 MB."));
          continue;
        }
        CieloArquivoLido lido = parser.ler(nome, a.bytes());
        erros.addAll(lido.erros());
        lidos.add(lido);
        auditoria.add(infoArquivo(nome, lido, a.bytes()));
      }
      arquivosJson = CieloJson.escrever(auditoria);
      if (!erros.isEmpty()) {
        throw new CieloErrosException(erros);
      }

      CieloResultadoCalculo calculo = processador.processar(lidos, relogio.hoje());
      if (!calculo.ok()) {
        throw new CieloErrosException(calculo.erros());
      }
      if (calculo.estabelecimento() == null) {
        throw new CieloErrosException(
            List.of(
                new CieloErro(
                    "E01", "Não foi possível identificar o estabelecimento nos arquivos.")));
      }
      estabelecimento = calculo.estabelecimento();

      exigirConfirmacaoSeApagarMais(calculo, confirmarSubstituicao);

      if (Duration.ofNanos(System.nanoTime() - inicio).compareTo(TEMPO_MAXIMO) > 0) {
        throw new CieloErrosException(
            List.of(
                new CieloErro(
                    "TEMPO", "O processamento demorou demais. Nada foi alterado. Tente de novo.")));
      }

      persistencia.substituir(calculo, usuario, agora, arquivosJson);

      List<CieloImportacaoResponse.Aviso> avisos =
          calculo.avisos().stream()
              .map(a -> new CieloImportacaoResponse.Aviso(a.codigo(), a.mensagem()))
              .toList();
      long recusadas = calculo.recusadas().size();
      return new CieloImportacaoResponse(
          "Dados atualizados.",
          arquivos.size(),
          calculo.qtdAprovadas(),
          recusadas,
          calculo.periodoInicio(),
          calculo.periodoFim(),
          avisos);
    } catch (CieloErrosException e) {
      registrarErroSemQuebrar(estabelecimento, usuario, agora, arquivosJson, e);
      throw e;
    } finally {
      trava.unlock();
    }
  }

  /**
   * Passo 7: se o período do envio não cobre o que já estava salvo, os dados atuais serão perdidos
   * — pede confirmação.
   */
  private void exigirConfirmacaoSeApagarMais(CieloResultadoCalculo calculo, boolean confirmou) {
    if (confirmou) {
      return;
    }
    CieloCarga atual = cargaRepository.findById(calculo.estabelecimento()).orElse(null);
    if (atual == null || atual.periodoInicio() == null || calculo.periodoInicio() == null) {
      return;
    }
    LocalDate salvoIni = atual.periodoInicio();
    LocalDate salvoFim = atual.periodoFim();
    boolean cobre =
        !calculo.periodoInicio().isAfter(salvoIni) && !calculo.periodoFim().isBefore(salvoFim);
    if (!cobre) {
      throw new CieloPrecisaConfirmarException(
          "Este envio cobre de "
              + calculo.periodoInicio().format(DD_MM)
              + " a "
              + calculo.periodoFim().format(DD_MM)
              + ". Os dados atuais ("
              + salvoIni.format(DD_MM)
              + " a "
              + salvoFim.format(DD_MM)
              + ") serão apagados. Continuar?");
    }
  }

  private void registrarErroSemQuebrar(
      String estab,
      String usuario,
      LocalDateTime agora,
      String arquivosJson,
      CieloErrosException e) {
    try {
      List<Map<String, String>> detalhes = new ArrayList<>();
      for (CieloErro erro : e.getErros()) {
        // Só código e mensagem pronta: nunca o conteúdo da linha.
        detalhes.add(Map.of("codigo", erro.codigo(), "mensagem", erro.mensagem()));
      }
      persistencia.registrarErro(estab, usuario, agora, arquivosJson, CieloJson.escrever(detalhes));
    } catch (RuntimeException ex) {
      log.warn("Não foi possível registrar o log do envio com erro: {}", ex.getMessage());
    }
  }

  private Map<String, Object> infoArquivo(String nome, CieloArquivoLido lido, byte[] bytes) {
    Map<String, Object> m = new LinkedHashMap<>();
    m.put("nome", nome);
    m.put("tipo", lido.tipo().name());
    m.put("tamanho", bytes.length);
    m.put("sha256", sha256(bytes));
    m.put("linhas", lido.linhas().size());
    return m;
  }

  static String sha256(byte[] bytes) {
    try {
      return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
  }

  /** Só o nome do arquivo (sem pastas) e sem caracteres de controle. */
  private static String nomeSeguro(String nome) {
    String n = nome == null ? "arquivo" : nome;
    n = n.substring(Math.max(n.lastIndexOf('/'), n.lastIndexOf('\\')) + 1);
    n = n.replaceAll("\\p{Cntrl}", "");
    return n.isBlank()
        ? "arquivo"
        : new String(n.getBytes(StandardCharsets.UTF_8), StandardCharsets.UTF_8);
  }
}
