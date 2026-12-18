package com.hortifruti.sl.hortifruti.service.cielo;

import com.hortifruti.sl.hortifruti.dto.cielo.CieloErro;
import com.hortifruti.sl.hortifruti.model.cielo.CieloFormaCategoria;
import com.hortifruti.sl.hortifruti.model.cielo.CieloOrigem;
import com.hortifruti.sl.hortifruti.model.cielo.CieloStatusCategoria;
import com.hortifruti.sl.hortifruti.model.cielo.CieloVenda;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/**
 * Lê um CSV exportado do portal da Cielo (não é CSV puro: tem ~20 linhas de texto antes da tabela,
 * pode ter duas colunas com o mesmo nome, e vem em Windows-1252). Não grava nada: devolve as vendas
 * e a lista de erros bloqueantes. Dados pessoais (cartão, Pix, pagador) nunca saem daqui.
 */
@Component
public class CieloArquivoParser {

  public static final int MAX_LINHAS = 100_000;
  public static final long MAX_BYTES = 10L * 1024 * 1024;

  /** Sentinela da Cielo para "sem data" (vendas não aprovadas). */
  private static final LocalDate DATA_SENTINELA = LocalDate.of(1001, 1, 1);

  private static final DateTimeFormatter DATA =
      DateTimeFormatter.ofPattern("dd/MM/uuuu").withResolverStyle(ResolverStyle.STRICT);

  private static final Charset WINDOWS_1252 = Charset.forName("windows-1252");
  private static final Pattern DATAS = Pattern.compile("(\\d{2}/\\d{2}/\\d{4})");
  private static final Pattern HORAS =
      Pattern.compile("(\\d{2})[.:](\\d{2})[.:](\\d{2})\\D{1,6}?(\\d{2})[.:](\\d{2})[.:](\\d{2})");
  private static final Pattern ESTABELECIMENTO =
      Pattern.compile("^Estabelecimento:\\s*(\\d+)\\s*$", Pattern.CASE_INSENSITIVE);

  public CieloArquivoLido ler(String nome, byte[] bytes) {
    List<CieloErro> erros = new ArrayList<>();
    String texto = decodificar(bytes);
    String[] linhas = texto.split("\\r?\\n", -1);

    if (linhas.length > MAX_LINHAS + 100) {
      erros.add(
          new CieloErro(
              "E10",
              "O arquivo \"" + nome + "\" tem linhas demais (máximo de " + MAX_LINHAS + ")."));
      return vazio(nome, CieloArquivoTipo.DESCONHECIDO, erros);
    }

    int idxTabela = -1;
    boolean resumo = false;
    for (int i = 0; i < linhas.length; i++) {
      String n = CieloFormaCategoria.normalizar(linhas[i]);
      if (n.startsWith("data da venda;hora da venda;")) {
        idxTabela = i;
        break;
      }
      if (n.startsWith("data da venda;") && n.contains("quantidade de vendas")) {
        resumo = true;
        idxTabela = i;
        break;
      }
    }

    if (idxTabela < 0) {
      erros.add(
          new CieloErro("E01", "Não encontramos a tabela de vendas no arquivo \"" + nome + "\"."));
      return vazio(nome, CieloArquivoTipo.DESCONHECIDO, erros);
    }
    if (resumo) {
      erros.add(
          new CieloErro(
              "E02",
              "Este arquivo é o resumo por dia. Envie o relatório \"Detalhado de vendas\" "
                  + "(histórico ou de hoje)."));
      return vazio(nome, CieloArquivoTipo.RESUMO, erros);
    }

    List<String> cabecalho = dividir(linhas[idxTabela]);
    Map<String, Integer> col = new HashMap<>();
    for (int i = 0; i < cabecalho.size(); i++) {
      // Primeira ocorrência vence: o histórico tem duas colunas "ID recorrência".
      col.putIfAbsent(CieloFormaCategoria.normalizar(cabecalho.get(i)), i);
    }

    CieloArquivoTipo tipo = identificarTipo(col);
    if (tipo == CieloArquivoTipo.DESCONHECIDO) {
      erros.add(new CieloErro("E02", "Arquivo não reconhecido como relatório de vendas da Cielo."));
      return vazio(nome, tipo, erros);
    }

    // ---- Texto antes da tabela (período, filtro de hora, estabelecimento, totalizador) ----
    String estabCabecalho = null;
    LocalDate periodoInicio = null;
    LocalDate periodoFim = null;
    LocalTime horaFim = null;
    int idxTotalizador = -1;
    for (int i = 0; i < idxTabela; i++) {
      String linha = linhas[i].trim();
      String n = CieloFormaCategoria.normalizar(linha);
      if (n.equals("totalizador")) {
        idxTotalizador = i;
      } else if (n.startsWith("data da venda:")) {
        Matcher m = DATAS.matcher(linha);
        List<LocalDate> datas = new ArrayList<>();
        while (m.find()) {
          LocalDate d = parseData(m.group(1));
          if (d != null) {
            datas.add(d);
          }
        }
        if (!datas.isEmpty()) {
          periodoInicio = datas.get(0);
          periodoFim = datas.get(datas.size() - 1);
        }
      } else if (n.startsWith("hora da venda:")) {
        Matcher m = HORAS.matcher(linha);
        if (m.find()) {
          horaFim =
              LocalTime.of(
                  Integer.parseInt(m.group(4)),
                  Integer.parseInt(m.group(5)),
                  Integer.parseInt(m.group(6)));
        }
      } else if (estabCabecalho == null) {
        Matcher m = ESTABELECIMENTO.matcher(linha);
        if (m.matches()) {
          estabCabecalho = m.group(1);
        }
      }
    }

    // ---- Linhas de dados ----
    List<CieloArquivoLido.Linha> lidas = new ArrayList<>();
    Set<String> chaves = new HashSet<>();
    long somaBruto = 0;
    long somaTaxa = 0;
    long somaLiquido = 0;
    int totalLinhas = 0;
    boolean historico = tipo == CieloArquivoTipo.HISTORICO;

    for (int i = idxTabela + 1; i < linhas.length; i++) {
      if (linhas[i].isBlank()) {
        continue;
      }
      int numeroLinha = i + 1;
      List<String> c = dividir(linhas[i]);
      if (c.size() == cabecalho.size() + 1 && c.get(c.size() - 1).isEmpty()) {
        c = c.subList(0, c.size() - 1);
      }
      if (c.size() != cabecalho.size()) {
        erros.add(
            new CieloErro(
                "E03", "Linha " + numeroLinha + " do arquivo \"" + nome + "\" está incompleta."));
        continue;
      }
      totalLinhas++;

      LinhaLida ll = lerLinha(c, col, tipo, estabCabecalho, numeroLinha);
      if (ll.erro != null) {
        erros.add(
            new CieloErro(
                ll.codigoErro,
                "Linha " + numeroLinha + " do arquivo \"" + nome + "\": " + ll.erro));
        continue;
      }
      CieloVenda v = ll.venda;
      if (!chaves.add(v.chave())) {
        erros.add(
            new CieloErro(
                "E06", "Venda repetida no arquivo \"" + nome + "\" (NSU " + v.getNsu() + ")."));
        continue;
      }
      somaBruto += v.getValorBrutoCent();
      somaTaxa += v.getTaxaCent();
      somaLiquido += v.getValorLiquidoCent() == null ? 0 : v.getValorLiquidoCent();
      lidas.add(new CieloArquivoLido.Linha(v, ll.parcelada));
    }

    if (totalLinhas > MAX_LINHAS) {
      erros.add(
          new CieloErro(
              "E10",
              "O arquivo \"" + nome + "\" tem linhas demais (máximo de " + MAX_LINHAS + ")."));
    }

    // ---- Conferência com o totalizador (só se o arquivo não teve erro de linha) ----
    boolean temTotalizador = idxTotalizador >= 0 && idxTotalizador + 2 < idxTabela;
    if (temTotalizador && erros.isEmpty()) {
      CieloErro divergencia =
          conferirTotalizador(
              nome,
              linhas[idxTotalizador + 1],
              linhas[idxTotalizador + 2],
              historico,
              totalLinhas,
              somaBruto,
              somaTaxa,
              somaLiquido);
      if (divergencia != null) {
        erros.add(divergencia);
      }
    }

    // Período: o do cabeçalho; só cai para as datas das linhas se o cabeçalho não trouxe.
    if (periodoInicio == null && !lidas.isEmpty()) {
      periodoInicio =
          lidas.stream().map(l -> l.venda().getDataVenda()).min(LocalDate::compareTo).get();
      periodoFim =
          lidas.stream().map(l -> l.venda().getDataVenda()).max(LocalDate::compareTo).get();
    }

    return new CieloArquivoLido(
        nome,
        tipo,
        estabCabecalho,
        periodoInicio,
        periodoFim,
        horaFim,
        temTotalizador,
        erros.isEmpty() ? lidas : List.of(),
        erros);
  }

  // ------------------------------------------------------------------------------------------

  private static final class LinhaLida {
    CieloVenda venda;
    boolean parcelada;
    String erro;
    String codigoErro;
  }

  private LinhaLida lerLinha(
      List<String> c,
      Map<String, Integer> col,
      CieloArquivoTipo tipo,
      String estabCabecalho,
      int numeroLinha) {
    LinhaLida r = new LinhaLida();
    boolean historico = tipo == CieloArquivoTipo.HISTORICO;

    LocalDate dataVenda = parseData(celula(c, col, "data da venda"));
    LocalTime horaVenda = parseHora(celula(c, col, "hora da venda"));
    String forma = celula(c, col, "forma de pagamento");
    Long bruto = tentarCentavos(celula(c, col, "valor bruto"));
    String status = celula(c, col, "status da venda");
    String estab = celula(c, col, "estabelecimento");
    if (estab.isEmpty()) {
      estab = estabCabecalho == null ? "" : estabCabecalho;
    }

    if (dataVenda == null
        || horaVenda == null
        || bruto == null
        || forma.isEmpty()
        || estab.isEmpty()) {
      r.codigoErro = "E04";
      r.erro = "valor ou data inválidos.";
      return r;
    }

    CieloStatusCategoria statusCat = CieloStatusCategoria.classificar(status);
    boolean aprovada = statusCat == CieloStatusCategoria.APROVADA;

    long taxa = 0;
    Long liquido = null;
    LocalDate dataPrevista = null;
    if (historico) {
      Long t = tentarCentavos(celula(c, col, "valor taxa/tarifa"));
      Long l = tentarCentavos(celula(c, col, "valor liquido"));
      String prevTexto = celula(c, col, "data prevista do pagamento");
      dataPrevista = parseData(prevTexto);
      boolean prevInvalida =
          !prevTexto.isEmpty()
              && !prevTexto.equals("\\N")
              && dataPrevista == null
              && !prevTexto.equals("01/01/1001");
      if (DATA_SENTINELA.equals(dataPrevista)) {
        dataPrevista = null;
      }
      if (aprovada) {
        if (t == null || l == null || prevInvalida) {
          r.codigoErro = "E04";
          r.erro = "valor ou data inválidos.";
          return r;
        }
        if (dataPrevista == null) {
          r.codigoErro = "E09";
          r.erro = "venda aprovada sem data de pagamento.";
          return r;
        }
      }
      taxa = t == null ? 0 : t;
      liquido = l == null ? 0 : l;
    }

    Integer parcelas = parseInteiro(celula(c, col, "quantidade total de parcelas"));
    boolean parcelada =
        CieloFormaCategoria.normalizar(celula(c, col, "parcelado cliente")).equals("sim")
            || (parcelas != null && parcelas > 1)
            || CieloFormaCategoria.normalizar(forma).contains("parcelado");
    if (parcelada && statusCat == CieloStatusCategoria.APROVADA) {
      statusCat = CieloStatusCategoria.OUTRO;
    }

    String nsu = celula(c, col, "nsu/doc");
    if (nsu.isEmpty()) {
      nsu = "SEM-NSU-L" + numeroLinha;
    }
    String motivo = semNulo(celula(c, col, "motivo"));

    r.venda =
        CieloVenda.builder()
            .estabelecimento(estab)
            .dataVenda(dataVenda)
            .horaVenda(horaVenda)
            .formaPagamento(forma)
            .formaCategoria(CieloFormaCategoria.classificar(forma))
            .bandeira(semNulo(celula(c, col, "bandeira")))
            .valorBrutoCent(bruto)
            .taxaCent(taxa)
            .valorLiquidoCent(liquido)
            .status(status.isEmpty() ? "(sem status)" : status)
            .statusCategoria(statusCat)
            .motivo(motivo)
            .dataLancamento(parseData(celula(c, col, "data do lancamento")))
            .dataPrevistaPagamento(dataPrevista)
            .estimado(!historico)
            .origem(historico ? CieloOrigem.HISTORICO : CieloOrigem.HOJE)
            .nsu(nsu)
            .codigoAutorizacao(semNulo(celula(c, col, "codigo de autorizacao")))
            .numeroMaquina(semNulo(celula(c, col, "numero da maquina")))
            .tipoCaptura(semNulo(celula(c, col, "tipo de captura")))
            .parcelas(parcelas)
            .build();
    r.parcelada = parcelada;
    return r;
  }

  private CieloErro conferirTotalizador(
      String nome,
      String linhaNomes,
      String linhaValores,
      boolean historico,
      int qtd,
      long bruto,
      long taxa,
      long liquido) {
    List<String> nomes = dividir(linhaNomes);
    List<String> valores = dividir(linhaValores);
    Map<String, Integer> idx = new HashMap<>();
    for (int i = 0; i < nomes.size(); i++) {
      idx.putIfAbsent(CieloFormaCategoria.normalizar(nomes.get(i)), i);
    }
    try {
      Integer iq = idx.get("quantidade de vendas");
      Integer ib = idx.get("valor bruto");
      if (iq == null || ib == null || valores.size() <= Math.max(iq, ib)) {
        return null; // formato inesperado do totalizador: não bloqueia, só não confere
      }
      boolean confere =
          Integer.parseInt(valores.get(iq).trim()) == qtd
              && CieloDinheiro.parseCentavos(valores.get(ib)) != null
              && CieloDinheiro.parseCentavos(valores.get(ib)) == bruto;
      if (historico) {
        Integer it = idx.get("taxa/tarifa");
        Integer il = idx.get("valor liquido");
        if (it != null && il != null && valores.size() > Math.max(it, il)) {
          Long t = CieloDinheiro.parseCentavos(valores.get(it));
          Long l = CieloDinheiro.parseCentavos(valores.get(il));
          confere = confere && t != null && t == taxa && l != null && l == liquido;
        }
      }
      return confere
          ? null
          : new CieloErro(
              "E05",
              "O arquivo \""
                  + nome
                  + "\" não bate com o total informado pela Cielo. Exporte de novo.");
    } catch (RuntimeException e) {
      return new CieloErro(
          "E05",
          "O arquivo \"" + nome + "\" não bate com o total informado pela Cielo. Exporte de novo.");
    }
  }

  private static CieloArquivoTipo identificarTipo(Map<String, Integer> col) {
    if (col.containsKey("data prevista do pagamento") && col.containsKey("valor liquido")) {
      return CieloArquivoTipo.HISTORICO;
    }
    if (col.containsKey("valor bruto")
        && col.containsKey("hora da venda")
        && !col.containsKey("valor liquido")) {
      return CieloArquivoTipo.HOJE;
    }
    if (col.containsKey("quantidade de vendas")) {
      return CieloArquivoTipo.RESUMO;
    }
    return CieloArquivoTipo.DESCONHECIDO;
  }

  private static CieloArquivoLido vazio(String nome, CieloArquivoTipo tipo, List<CieloErro> erros) {
    return new CieloArquivoLido(nome, tipo, null, null, null, null, false, List.of(), erros);
  }

  /** UTF-8 estrito primeiro (se for válido, aceita); senão Windows-1252. Nunca deixa "�" passar. */
  static String decodificar(byte[] bytes) {
    int inicio = 0;
    if (bytes.length >= 3
        && (bytes[0] & 0xFF) == 0xEF
        && (bytes[1] & 0xFF) == 0xBB
        && (bytes[2] & 0xFF) == 0xBF) {
      inicio = 3;
    }
    ByteBuffer buf = ByteBuffer.wrap(bytes, inicio, bytes.length - inicio);
    String texto;
    try {
      texto =
          StandardCharsets.UTF_8
              .newDecoder()
              .onMalformedInput(CodingErrorAction.REPORT)
              .onUnmappableCharacter(CodingErrorAction.REPORT)
              .decode(buf)
              .toString();
    } catch (CharacterCodingException e) {
      texto = new String(bytes, inicio, bytes.length - inicio, WINDOWS_1252);
    }
    return texto.replace("\uFFFD", "");
  }

  /** Divide por ';' respeitando aspas. Campo só com espaços entre aspas vira vazio (trim). */
  static List<String> dividir(String linha) {
    List<String> out = new ArrayList<>();
    StringBuilder sb = new StringBuilder();
    boolean aspas = false;
    for (int i = 0; i < linha.length(); i++) {
      char ch = linha.charAt(i);
      if (ch == '"') {
        aspas = !aspas;
      } else if (ch == ';' && !aspas) {
        out.add(sb.toString().trim());
        sb.setLength(0);
      } else {
        sb.append(ch);
      }
    }
    out.add(sb.toString().trim());
    return out;
  }

  private static String celula(List<String> c, Map<String, Integer> col, String nome) {
    Integer i = col.get(nome);
    return i == null || i >= c.size() ? "" : c.get(i);
  }

  private static String semNulo(String s) {
    return s == null || s.isEmpty() || s.equals("\\N") ? null : s;
  }

  private static Long tentarCentavos(String s) {
    try {
      return CieloDinheiro.parseCentavos(s);
    } catch (IllegalArgumentException e) {
      return null;
    }
  }

  private static LocalDate parseData(String s) {
    if (s == null || s.isBlank()) {
      return null;
    }
    try {
      return LocalDate.parse(s.trim(), DATA);
    } catch (DateTimeParseException e) {
      return null;
    }
  }

  private static LocalTime parseHora(String s) {
    if (s == null || s.isBlank()) {
      return null;
    }
    try {
      return LocalTime.parse(s.trim());
    } catch (DateTimeParseException e) {
      return null;
    }
  }

  private static Integer parseInteiro(String s) {
    try {
      return s == null || s.isBlank() ? null : Integer.valueOf(s.trim());
    } catch (NumberFormatException e) {
      return null;
    }
  }
}
