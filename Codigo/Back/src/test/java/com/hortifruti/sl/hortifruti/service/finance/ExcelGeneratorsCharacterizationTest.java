package com.hortifruti.sl.hortifruti.service.finance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.hortifruti.sl.hortifruti.dto.bb.BBExtratoLinha;
import com.hortifruti.sl.hortifruti.dto.sicoob.SicoobExtratoLinha;
import com.hortifruti.sl.hortifruti.dto.sicoob.SicoobExtratoResponse;
import com.hortifruti.sl.hortifruti.model.finance.Bank;
import com.hortifruti.sl.hortifruti.model.finance.Category;
import com.hortifruti.sl.hortifruti.model.finance.Statement;
import com.hortifruti.sl.hortifruti.model.finance.Transaction;
import com.hortifruti.sl.hortifruti.service.finance.bb.BBExtratoExcelGenerator;
import com.hortifruti.sl.hortifruti.service.finance.bb.BBExtratoLayoutService;
import com.hortifruti.sl.hortifruti.service.finance.sicoob.SicoobExtratoExcelGenerator;
import com.hortifruti.sl.hortifruti.service.finance.sicoob.SicoobExtratoLayoutService;
import com.hortifruti.sl.hortifruti.service.finance.transaction.TransactionCategoryClassifier;
import com.hortifruti.sl.hortifruti.service.finance.transaction.TransactionReportExcelGenerator;
import com.hortifruti.sl.hortifruti.support.PlanilhaSnapshot;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.FillPatternType;
import org.apache.poi.ss.usermodel.HorizontalAlignment;
import org.apache.poi.ss.usermodel.IndexedColors;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Caracteriza, de forma SEMÂNTICA, as planilhas geradas por {@link
 * TransactionReportExcelGenerator}, {@link BBExtratoExcelGenerator} e {@link
 * SicoobExtratoExcelGenerator}: o arquivo é gerado, REABERTO com o Apache POI e inspecionado (abas,
 * cabeçalhos, linhas, valores, formato monetário, fontes, cores, preenchimento, alinhamento,
 * larguras, região mesclada). Não compara bytes (carimbos e a serialização interna variam).
 *
 * <p>Além das asserções explícitas, cada planilha é comparada a uma "fotografia" de referência em
 * {@code src/test/resources/excel/*.golden.txt}, gerada com o Apache POI 5.5.1 (antes da troca para
 * o POI 6). Para regenerar de propósito: {@code -Dexcel.golden.update=true}.
 *
 * <p>Limite: prova que o conteúdo e o formato que o usuário vê são os mesmos; não abre o arquivo no
 * Microsoft Excel nem no LibreOffice (a conferência estrutural é o OOXML bem formado).
 */
class ExcelGeneratorsCharacterizationTest {

  private static final Path GOLDEN = Path.of("src", "test", "resources", "excel");
  private static final String FORMATO_VALOR = "\"R$ \"#,##0.00\" C\";\"R$ \"#,##0.00\" D\"";

  // ----------------------------------------------------------------------------- utilitários

  private static void conferirReferencia(String nome, String atual) throws IOException {
    Path arquivo = GOLDEN.resolve(nome + ".golden.txt");
    if (Boolean.getBoolean("excel.golden.update")) {
      Files.createDirectories(GOLDEN);
      Files.writeString(arquivo, atual);
      return;
    }
    assertThat(arquivo).as("referência %s (gere com -Dexcel.golden.update=true)", arquivo).exists();
    assertThat(atual).isEqualTo(Files.readString(arquivo));
  }

  private static Workbook abrir(byte[] xlsx) throws IOException {
    return new XSSFWorkbook(new ByteArrayInputStream(xlsx));
  }

  /** Todo arquivo interno do pacote é XML bem formado e as partes essenciais existem. */
  private static void conferirEstruturaOoxml(byte[] xlsx) throws Exception {
    assertThat(PlanilhaSnapshot.partes(xlsx))
        .contains(
            "[Content_Types].xml",
            "_rels/.rels",
            "xl/workbook.xml",
            "xl/styles.xml",
            "xl/worksheets/sheet1.xml");
    DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
    f.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
    f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
    try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(xlsx))) {
      for (ZipEntry e = zip.getNextEntry(); e != null; e = zip.getNextEntry()) {
        if (e.getName().endsWith(".xml") || e.getName().endsWith(".rels")) {
          byte[] conteudo = zip.readAllBytes();
          f.newDocumentBuilder().parse(new ByteArrayInputStream(conteudo));
        }
      }
    }
  }

  private static String texto(Row row, int col) {
    Cell c = row.getCell(col);
    return c == null ? null : c.getStringCellValue();
  }

  // ----------------------------------------------------------------------------- Transações

  private static TransactionReportExcelGenerator geradorTransacoes() {
    TransactionCategoryClassifier classificador = mock(TransactionCategoryClassifier.class);
    when(classificador.categoryLabel(any())).thenAnswer(i -> "Categoria " + i.getArgument(0));
    return new TransactionReportExcelGenerator(classificador);
  }

  private static Transaction transacao(
      LocalDate data, String historico, String valor, Bank banco, Category categoria) {
    return Transaction.builder()
        .transactionDate(data)
        .history(historico)
        .amount(new BigDecimal(valor))
        .category(categoria)
        .statement(banco == null ? null : Statement.builder().bank(banco).build())
        .build();
  }

  private static List<Transaction> transacoesVariadas() {
    Category c = Category.values()[0];
    Category c2 = Category.values()[Category.values().length - 1];
    return List.of(
        transacao(
            LocalDate.of(2026, 12, 1),
            "Venda balcão — açaí & café <1>",
            "1234.565",
            Bank.BANCO_DO_BRASIL,
            c),
        transacao(LocalDate.of(2026, 12, 2), "Pagamento fornecedor", "-99999.99", Bank.SICOOB, c2),
        transacao(LocalDate.of(2026, 12, 3), "Arredondamento negativo", "-0.005", Bank.UNKNOWN, c),
        transacao(LocalDate.of(2026, 12, 4), "Valor zero", "0.00", null, c2),
        transacao(LocalDate.of(2026, 12, 5), "Valor alto", "9999999.99", Bank.SICOOB, c),
        transacao(LocalDate.of(2027, 1, 15), "x".repeat(300), "10.10", Bank.BANCO_DO_BRASIL, c2),
        transacao(LocalDate.of(2027, 2, 28), null, "3.335", Bank.SICOOB, c));
  }

  @Test
  @DisplayName("Transações: estrutura, valores, formatos e estilos de cada célula")
  void relatorioDeTransacoes() throws Exception {
    byte[] xlsx = geradorTransacoes().generate(transacoesVariadas());

    conferirEstruturaOoxml(xlsx);
    try (Workbook wb = abrir(xlsx)) {
      assertThat(wb.getNumberOfSheets()).isEqualTo(1);
      Sheet sheet = wb.getSheetAt(0);
      assertThat(sheet.getSheetName()).isEqualTo("Relatório de Transações");
      assertThat(sheet.getPhysicalNumberOfRows()).isEqualTo(1 + 7);
      assertThat(sheet.getColumnWidth(3)).isEqualTo(256 * 60);
      assertThat(sheet.getColumnWidth(4)).isEqualTo(256 * 15);

      Row cab = sheet.getRow(0);
      assertThat(cab.getLastCellNum()).isEqualTo((short) 5);
      for (int c = 0; c < 5; c++) {
        Cell cell = cab.getCell(c);
        assertThat(cell.getCellType()).isEqualTo(CellType.STRING);
        assertThat(wb.getFontAt(cell.getCellStyle().getFontIndex()).getBold())
            .as("cabeçalho %d", c)
            .isTrue();
        assertThat(cell.getCellStyle().getFillPattern())
            .isEqualTo(FillPatternType.SOLID_FOREGROUND);
      }

      Row r1 = sheet.getRow(1);
      assertThat(texto(r1, 0)).isEqualTo("01/12/2026");
      assertThat(texto(r1, 1)).isEqualTo("BB");
      assertThat(texto(r1, 2)).isEqualTo("Categoria " + Category.values()[0]);
      assertThat(texto(r1, 3)).isEqualTo("Venda balcão — açaí & café <1>");
      assertThat(r1.getCell(4).getCellType()).isEqualTo(CellType.NUMERIC);
      assertThat(r1.getCell(4).getNumericCellValue()).isEqualTo(1234.57);

      // Débito: o valor é gravado em módulo (o formato/cor indicam o sinal).
      Row r2 = sheet.getRow(2);
      assertThat(texto(r2, 1)).isEqualTo("Sicoob");
      assertThat(r2.getCell(4).getNumericCellValue()).isEqualTo(99999.99);
      Row r3 = sheet.getRow(3);
      assertThat(texto(r3, 1)).isEqualTo("-");
      assertThat(r3.getCell(4).getNumericCellValue()).isEqualTo(0.01);
      assertThat(sheet.getRow(4).getCell(4).getNumericCellValue()).isEqualTo(0.0);
      assertThat(texto(sheet.getRow(4), 1)).isEqualTo("-");
      assertThat(sheet.getRow(5).getCell(4).getNumericCellValue()).isEqualTo(9999999.99);
      assertThat(texto(sheet.getRow(6), 3)).hasSize(300);
      assertThat(sheet.getRow(7).getCell(3).getCellType()).isEqualTo(CellType.BLANK);
      assertThat(sheet.getRow(7).getCell(4).getNumericCellValue()).isEqualTo(3.34);

      // Débito e crédito usam estilos diferentes (cor da fonte).
      short corCredito = wb.getFontAt(r1.getCell(4).getCellStyle().getFontIndex()).getColor();
      short corDebito = wb.getFontAt(r2.getCell(4).getCellStyle().getFontIndex()).getColor();
      assertThat(corDebito).isNotEqualTo(corCredito);
      // O formato numérico é o mesmo para crédito e débito; só a cor da fonte os diferencia.
      assertThat(r1.getCell(4).getCellStyle().getDataFormatString()).isEqualTo("#,##0.00");
      assertThat(r2.getCell(4).getCellStyle().getDataFormatString()).isEqualTo("#,##0.00");
    }
    conferirReferencia("transacoes-variadas", PlanilhaSnapshot.de(xlsx, 0, 1, 2));
  }

  @Test
  @DisplayName("Transações: lista vazia gera só o cabeçalho")
  void relatorioDeTransacoesVazio() throws Exception {
    byte[] xlsx = geradorTransacoes().generate(List.of());

    conferirEstruturaOoxml(xlsx);
    try (Workbook wb = abrir(xlsx)) {
      assertThat(wb.getSheetAt(0).getPhysicalNumberOfRows()).isEqualTo(1);
    }
    conferirReferencia("transacoes-vazio", PlanilhaSnapshot.de(xlsx, 0, 1, 2));
  }

  @Test
  @DisplayName("Transações: 3.000 linhas (arquivo grande) mantêm ordem e valores")
  void relatorioDeTransacoesGrande() throws Exception {
    List<Transaction> muitas = new ArrayList<>();
    for (int i = 0; i < 3000; i++) {
      muitas.add(
          transacao(
              LocalDate.of(2026, 1, 1).plusDays(i % 365),
              "Lançamento " + i,
              (i % 2 == 0 ? "" : "-") + (i + 0.25),
              i % 3 == 0 ? Bank.SICOOB : Bank.BANCO_DO_BRASIL,
              Category.values()[0]));
    }

    long ini = System.nanoTime();
    byte[] xlsx = geradorTransacoes().generate(muitas);
    long ms = (System.nanoTime() - ini) / 1_000_000;
    System.out.println("[excel-perf] 3000 linhas: " + ms + " ms, " + xlsx.length + " bytes");

    // O gerador cria estilos/fontes POR LINHA (styles.xml cresce com as linhas) e a proteção
    // "zip bomb" do POI recusa reabrir o arquivo com a razão de compressão padrão (0,01). Relaxa só
    // aqui.
    double razaoAnterior = org.apache.poi.openxml4j.util.ZipSecureFile.getMinInflateRatio();
    org.apache.poi.openxml4j.util.ZipSecureFile.setMinInflateRatio(0);
    try (Workbook wb = abrir(xlsx)) {
      assertThat(wb.getNumCellStyles())
          .as("estilos criados por linha (limite do XSSF: 64.000)")
          .isGreaterThan(3000);
      Sheet s = wb.getSheetAt(0);
      assertThat(s.getPhysicalNumberOfRows()).isEqualTo(3001);
      assertThat(s.getLastRowNum()).isEqualTo(3000);
      assertThat(texto(s.getRow(1), 3)).isEqualTo("Lançamento 0");
      assertThat(texto(s.getRow(3000), 3)).isEqualTo("Lançamento 2999");
      assertThat(s.getRow(2).getCell(4).getNumericCellValue()).isEqualTo(1.25);
      assertThat(s.getRow(3000).getCell(4).getNumericCellValue()).isEqualTo(2999.25);
    } finally {
      org.apache.poi.openxml4j.util.ZipSecureFile.setMinInflateRatio(razaoAnterior);
    }
  }

  // ----------------------------------------------------------------------------- Extrato BB

  private static byte[] gerarBb(List<BBExtratoLinha> linhas) throws IOException {
    BBExtratoLayoutService layout = mock(BBExtratoLayoutService.class);
    when(layout.montarLinhas(any())).thenReturn(linhas);
    return new BBExtratoExcelGenerator(layout).generate(List.of());
  }

  private static List<BBExtratoLinha> linhasBb() {
    return List.of(
        new BBExtratoLinha(
            LocalDate.of(2026, 12, 1),
            "1234",
            "5678",
            "99999",
            "SALDO ANTERIOR",
            null,
            new BigDecimal("1000.00"),
            true),
        new BBExtratoLinha(
            LocalDate.of(2026, 12, 2),
            "0001",
            "0002",
            "123",
            "Depósito em conta",
            new BigDecimal("250.555"),
            new BigDecimal("1250.56"),
            false),
        new BBExtratoLinha(
            null, null, null, null, "complemento do lançamento acima", null, null, false),
        new BBExtratoLinha(
            LocalDate.of(2026, 12, 3),
            "0001",
            "0003",
            "124",
            "Pagamento boleto — ação",
            new BigDecimal("-1500.10"),
            new BigDecimal("-249.54"),
            false),
        new BBExtratoLinha(
            LocalDate.of(2026, 12, 31),
            null,
            null,
            null,
            "SALDO DO DIA",
            null,
            new BigDecimal("-249.54"),
            true),
        new BBExtratoLinha(
            LocalDate.of(2026, 12, 31),
            "0001",
            "0004",
            "125",
            "TOTAL EM DÉBITO",
            new BigDecimal("-0.005"),
            new BigDecimal("0"),
            true));
  }

  @Test
  @DisplayName("Extrato BB: título mesclado, cabeçalhos, larguras, valores monetários e estilos")
  void extratoBb() throws Exception {
    byte[] xlsx = gerarBb(linhasBb());

    conferirEstruturaOoxml(xlsx);
    try (Workbook wb = abrir(xlsx)) {
      assertThat(wb.getNumberOfSheets()).isEqualTo(1);
      Sheet sheet = wb.getSheetAt(0);
      assertThat(sheet.getSheetName()).isEqualTo("Extrato");
      assertThat(sheet.getPhysicalNumberOfRows()).isEqualTo(2 + 6);
      assertThat(sheet.getNumMergedRegions()).isEqualTo(1);
      assertThat(sheet.getMergedRegion(0).formatAsString()).isEqualTo("A1:G1");
      int[] largurasEsperadas = {10, 9, 9, 16, 42, 16, 16};
      for (int c = 0; c < 7; c++) {
        assertThat(sheet.getColumnWidth(c))
            .as("largura col %d", c)
            .isEqualTo(256 * largurasEsperadas[c]);
      }

      Row titulo = sheet.getRow(0);
      assertThat(texto(titulo, 0)).isEqualTo("EXTRATO CONTA CORRENTE - BANCO DO BRASIL");
      assertThat(
              wb.getFontAt(titulo.getCell(0).getCellStyle().getFontIndex()).getFontHeightInPoints())
          .isEqualTo((short) 14);
      assertThat(wb.getFontAt(titulo.getCell(0).getCellStyle().getFontIndex()).getBold()).isTrue();

      Row cab = sheet.getRow(1);
      List<String> cabecalhos = new ArrayList<>();
      cab.forEach(c -> cabecalhos.add(c.getStringCellValue()));
      assertThat(cabecalhos)
          .containsExactly("DATA", "AG.ORIGEM", "LOTE", "DOCUMENTO", "HISTÓRICO", "VALOR", "SALDO");
      assertThat(cab.getCell(0).getCellStyle().getFillForegroundColor())
          .isEqualTo(IndexedColors.GREY_25_PERCENT.getIndex());
      assertThat(cab.getCell(0).getCellStyle().getFillPattern())
          .isEqualTo(FillPatternType.SOLID_FOREGROUND);

      Row saldoAnterior = sheet.getRow(2);
      assertThat(texto(saldoAnterior, 0)).isEqualTo("01/12/2026");
      assertThat(texto(saldoAnterior, 4)).isEqualTo("SALDO ANTERIOR");
      assertThat(saldoAnterior.getCell(5).getCellType())
          .as("valor nulo = célula vazia")
          .isEqualTo(CellType.BLANK);
      assertThat(saldoAnterior.getCell(6).getNumericCellValue()).isEqualTo(1000.00);
      assertThat(wb.getFontAt(saldoAnterior.getCell(4).getCellStyle().getFontIndex()).getBold())
          .as("linha de destaque em negrito")
          .isTrue();

      Row credito = sheet.getRow(3);
      assertThat(credito.getCell(5).getNumericCellValue()).isEqualTo(250.56);
      assertThat(credito.getCell(5).getCellStyle().getDataFormatString()).isEqualTo(FORMATO_VALOR);
      assertThat(credito.getCell(4).getCellStyle().getAlignment())
          .isEqualTo(HorizontalAlignment.LEFT);
      assertThat(wb.getFontAt(credito.getCell(4).getCellStyle().getFontIndex()).getBold())
          .isFalse();

      Row complemento = sheet.getRow(4);
      assertThat(texto(complemento, 0)).isEmpty();
      assertThat(texto(complemento, 4)).isEqualTo("complemento do lançamento acima");

      Row debito = sheet.getRow(5);
      assertThat(debito.getCell(5).getNumericCellValue()).isEqualTo(-1500.10);
      assertThat(wb.getFontAt(debito.getCell(5).getCellStyle().getFontIndex()).getColor())
          .as("débito em vermelho")
          .isEqualTo(IndexedColors.RED.getIndex());
      assertThat(debito.getCell(5).getCellStyle().getDataFormatString()).isEqualTo(FORMATO_VALOR);

      Row arredondado = sheet.getRow(7);
      assertThat(arredondado.getCell(5).getNumericCellValue()).isEqualTo(-0.01);
      assertThat(wb.getFontAt(arredondado.getCell(5).getCellStyle().getFontIndex()).getBold())
          .isTrue();
    }
    conferirReferencia("extrato-bb", PlanilhaSnapshot.de(xlsx));
  }

  @Test
  @DisplayName("Extrato BB sem lançamentos: título mesclado e cabeçalho apenas")
  void extratoBbVazio() throws Exception {
    byte[] xlsx = gerarBb(List.of());

    try (Workbook wb = abrir(xlsx)) {
      assertThat(wb.getSheetAt(0).getPhysicalNumberOfRows()).isEqualTo(2);
      assertThat(wb.getSheetAt(0).getNumMergedRegions()).isEqualTo(1);
    }
    conferirReferencia("extrato-bb-vazio", PlanilhaSnapshot.de(xlsx));
  }

  @Test
  @DisplayName("Extrato BB com 3.000 lançamentos: ordem e valores preservados")
  void extratoBbGrande() throws Exception {
    List<BBExtratoLinha> muitas = new ArrayList<>();
    for (int i = 0; i < 3000; i++) {
      muitas.add(
          new BBExtratoLinha(
              LocalDate.of(2026, 1, 1).plusDays(i % 365),
              "0001",
              "L" + i,
              "D" + i,
              "Hist " + i,
              new BigDecimal(i % 2 == 0 ? i + ".10" : "-" + i + ".10"),
              new BigDecimal(i),
              i % 100 == 0));
    }

    byte[] xlsx = gerarBb(muitas);

    try (Workbook wb = abrir(xlsx)) {
      Sheet s = wb.getSheetAt(0);
      assertThat(s.getPhysicalNumberOfRows()).isEqualTo(3002);
      assertThat(texto(s.getRow(2), 4)).isEqualTo("Hist 0");
      assertThat(texto(s.getRow(3001), 4)).isEqualTo("Hist 2999");
      assertThat(s.getRow(3001).getCell(5).getNumericCellValue()).isEqualTo(-2999.10);
    }
  }

  // ----------------------------------------------------------------------------- Extrato Sicoob

  private static byte[] gerarSicoob(List<SicoobExtratoLinha> linhas) throws IOException {
    SicoobExtratoLayoutService layout = mock(SicoobExtratoLayoutService.class);
    when(layout.montarLinhas(any())).thenReturn(linhas);
    return new SicoobExtratoExcelGenerator(layout)
        .generate(new SicoobExtratoResponse(null, null, null, null, null, null, List.of()));
  }

  private static List<SicoobExtratoLinha> linhasSicoob() {
    return List.of(
        new SicoobExtratoLinha(
            LocalDate.of(2026, 12, 1), null, "SALDO ANTERIOR", new BigDecimal("500.00"), true),
        new SicoobExtratoLinha(
            LocalDate.of(2026, 12, 2),
            "DOC-1",
            "Pix recebido — João",
            new BigDecimal("1200.456"),
            false),
        new SicoobExtratoLinha(null, null, "complemento do pix", null, false),
        new SicoobExtratoLinha(
            LocalDate.of(2026, 12, 3), "DOC-2", "Tarifa", new BigDecimal("-15.90"), false),
        new SicoobExtratoLinha(
            LocalDate.of(2026, 12, 3), null, "SALDO DO DIA", new BigDecimal("-0.004"), true),
        new SicoobExtratoLinha(
            LocalDate.of(2026, 12, 31), "DOC-3", "y".repeat(250), new BigDecimal("0"), false));
  }

  @Test
  @DisplayName(
      "Extrato Sicoob: título mesclado, cabeçalhos, larguras, valores monetários e estilos")
  void extratoSicoob() throws Exception {
    byte[] xlsx = gerarSicoob(linhasSicoob());

    conferirEstruturaOoxml(xlsx);
    try (Workbook wb = abrir(xlsx)) {
      assertThat(wb.getNumberOfSheets()).isEqualTo(1);
      Sheet sheet = wb.getSheetAt(0);
      assertThat(sheet.getSheetName()).isEqualTo("Extrato");
      assertThat(sheet.getPhysicalNumberOfRows()).isEqualTo(2 + 6);
      assertThat(sheet.getNumMergedRegions()).isEqualTo(1);
      assertThat(sheet.getMergedRegion(0).formatAsString()).isEqualTo("A1:D1");
      int[] largurasEsperadas = {12, 14, 42, 24};
      for (int c = 0; c < 4; c++) {
        assertThat(sheet.getColumnWidth(c))
            .as("largura col %d", c)
            .isEqualTo(256 * largurasEsperadas[c]);
      }
      assertThat(texto(sheet.getRow(0), 0)).isEqualTo("EXTRATO CONTA CORRENTE");

      List<String> cabecalhos = new ArrayList<>();
      sheet.getRow(1).forEach(c -> cabecalhos.add(c.getStringCellValue()));
      assertThat(cabecalhos).containsExactly("DATA", "DOCUMENTO", "HISTÓRICO", "VALOR");

      Row saldoAnterior = sheet.getRow(2);
      assertThat(texto(saldoAnterior, 0)).isEqualTo("01/12/2026");
      assertThat(texto(saldoAnterior, 1)).isEmpty();
      assertThat(saldoAnterior.getCell(3).getNumericCellValue()).isEqualTo(500.00);
      assertThat(wb.getFontAt(saldoAnterior.getCell(2).getCellStyle().getFontIndex()).getBold())
          .isTrue();

      Row pix = sheet.getRow(3);
      assertThat(texto(pix, 1)).isEqualTo("DOC-1");
      assertThat(pix.getCell(3).getNumericCellValue()).isEqualTo(1200.46);
      assertThat(pix.getCell(3).getCellStyle().getDataFormatString()).isEqualTo(FORMATO_VALOR);

      Row complemento = sheet.getRow(4);
      assertThat(texto(complemento, 0)).isEmpty();
      assertThat(complemento.getCell(3).getCellType()).isEqualTo(CellType.BLANK);

      Row tarifa = sheet.getRow(5);
      assertThat(tarifa.getCell(3).getNumericCellValue()).isEqualTo(-15.90);
      assertThat(wb.getFontAt(tarifa.getCell(3).getCellStyle().getFontIndex()).getColor())
          .isEqualTo(IndexedColors.RED.getIndex());

      assertThat(sheet.getRow(6).getCell(3).getNumericCellValue()).isEqualTo(-0.0);
      assertThat(texto(sheet.getRow(7), 2)).hasSize(250);
    }
    conferirReferencia("extrato-sicoob", PlanilhaSnapshot.de(xlsx));
  }

  @Test
  @DisplayName("Extrato Sicoob sem transações: título mesclado e cabeçalho apenas")
  void extratoSicoobVazio() throws Exception {
    byte[] xlsx = gerarSicoob(List.of());

    try (Workbook wb = abrir(xlsx)) {
      assertThat(wb.getSheetAt(0).getPhysicalNumberOfRows()).isEqualTo(2);
    }
    conferirReferencia("extrato-sicoob-vazio", PlanilhaSnapshot.de(xlsx));
  }

  @Test
  @DisplayName("Extrato Sicoob com 3.000 transações: ordem e valores preservados")
  void extratoSicoobGrande() throws Exception {
    List<SicoobExtratoLinha> muitas = new ArrayList<>();
    for (int i = 0; i < 3000; i++) {
      muitas.add(
          new SicoobExtratoLinha(
              LocalDate.of(2026, 1, 1).plusDays(i % 365),
              "D" + i,
              "Hist " + i,
              new BigDecimal(i % 2 == 0 ? i + ".10" : "-" + i + ".10"),
              false));
    }

    byte[] xlsx = gerarSicoob(muitas);

    try (Workbook wb = abrir(xlsx)) {
      Sheet s = wb.getSheetAt(0);
      assertThat(s.getPhysicalNumberOfRows()).isEqualTo(3002);
      assertThat(texto(s.getRow(2), 2)).isEqualTo("Hist 0");
      assertThat(texto(s.getRow(3001), 2)).isEqualTo("Hist 2999");
      assertThat(s.getRow(3001).getCell(3).getNumericCellValue()).isEqualTo(-2999.10);
    }
  }
}
