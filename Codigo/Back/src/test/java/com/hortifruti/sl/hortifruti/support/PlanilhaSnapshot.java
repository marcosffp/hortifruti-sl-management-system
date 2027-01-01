package com.hortifruti.sl.hortifruti.support;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.Font;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

/**
 * "Fotografia" SEMÂNTICA de uma planilha {@code .xlsx}: reabre o arquivo com o POI e descreve, em
 * texto estável, abas, regiões mescladas, larguras de coluna, e para cada célula o tipo, o valor, a
 * fonte (negrito, tamanho, cor), o preenchimento, o alinhamento e o formato numérico.
 *
 * <p>Serve para comparar planilhas geradas por versões diferentes do Apache POI sem depender dos
 * bytes do arquivo (que variam com carimbos de data e com a serialização interna). Dois arquivos
 * com a mesma fotografia têm o mesmo conteúdo e a mesma aparência para o usuário no Excel.
 */
public final class PlanilhaSnapshot {

  private PlanilhaSnapshot() {}

  /** Fotografia sem exceções: compara a largura de todas as colunas. */
  public static String de(byte[] xlsx) throws IOException {
    return de(xlsx, new int[0]);
  }

  /**
   * @param colunasAutoajustadas colunas cuja largura vem de {@code autoSizeColumn}, que mede o
   *     texto com as FONTES DO SISTEMA e por isso varia entre máquinas (macOS x Linux do CI). Delas
   *     só se registra que a largura é positiva ("auto"), não o valor.
   */
  public static String de(byte[] xlsx, int... colunasAutoajustadas) throws IOException {
    java.util.Set<Integer> auto = new java.util.HashSet<>();
    for (int c : colunasAutoajustadas) {
      auto.add(c);
    }
    StringBuilder sb = new StringBuilder();
    try (Workbook wb = new XSSFWorkbook(new ByteArrayInputStream(xlsx))) {
      sb.append("abas=").append(wb.getNumberOfSheets()).append('\n');
      for (int s = 0; s < wb.getNumberOfSheets(); s++) {
        Sheet sheet = wb.getSheetAt(s);
        sb.append("aba[").append(s).append("] nome=").append(sheet.getSheetName()).append('\n');
        sb.append("  primeiraLinha=")
            .append(sheet.getFirstRowNum())
            .append(" ultimaLinha=")
            .append(sheet.getLastRowNum())
            .append(" linhasFisicas=")
            .append(sheet.getPhysicalNumberOfRows())
            .append('\n');
        List<String> mescladas = new ArrayList<>();
        for (CellRangeAddress r : sheet.getMergedRegions()) {
          mescladas.add(r.formatAsString());
        }
        sb.append("  mescladas=").append(mescladas).append('\n');
        int maxCol = 0;
        for (Row row : sheet) {
          maxCol = Math.max(maxCol, row.getLastCellNum());
        }
        StringBuilder larguras = new StringBuilder();
        for (int c = 0; c < maxCol; c++) {
          larguras.append(c).append('=');
          if (auto.contains(c)) {
            larguras.append(sheet.getColumnWidth(c) > 0 ? "auto" : "ZERO");
          } else {
            larguras.append(sheet.getColumnWidth(c));
          }
          larguras.append(' ');
        }
        sb.append("  larguras=").append(larguras.toString().trim()).append('\n');
        for (Row row : sheet) {
          sb.append("  linha ").append(row.getRowNum()).append('\n');
          for (Cell cell : row) {
            sb.append("    ").append(cell.getAddress().formatAsString()).append(' ');
            descrever(wb, cell, sb);
            sb.append('\n');
          }
        }
      }
    }
    return sb.toString();
  }

  private static void descrever(Workbook wb, Cell cell, StringBuilder sb) {
    switch (cell.getCellType()) {
      case STRING -> sb.append("STRING \"").append(cell.getStringCellValue()).append('"');
      case NUMERIC -> sb.append("NUMERIC ").append(cell.getNumericCellValue());
      case BLANK -> sb.append("BLANK");
      case BOOLEAN -> sb.append("BOOLEAN ").append(cell.getBooleanCellValue());
      case FORMULA -> sb.append("FORMULA ").append(cell.getCellFormula());
      default -> sb.append(cell.getCellType());
    }
    CellStyle st = cell.getCellStyle();
    Font f = wb.getFontAt(st.getFontIndex());
    sb.append(" | fonte[negrito=")
        .append(f.getBold())
        .append(" pt=")
        .append(f.getFontHeightInPoints())
        .append(" cor=")
        .append(f.getColor())
        .append(']')
        .append(" | fundo[padrao=")
        .append(st.getFillPattern())
        .append(" cor=")
        .append(st.getFillForegroundColor())
        .append(']')
        .append(" | alinh=")
        .append(st.getAlignment())
        .append('/')
        .append(st.getVerticalAlignment())
        .append(" | formato=")
        .append(st.getDataFormatString());
  }

  /**
   * Nomes das partes (arquivos internos) do pacote OOXML, ordenados: estrutura do {@code .xlsx}.
   */
  public static List<String> partes(byte[] xlsx) throws IOException {
    List<String> nomes = new ArrayList<>();
    try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(xlsx))) {
      for (ZipEntry e = zip.getNextEntry(); e != null; e = zip.getNextEntry()) {
        nomes.add(e.getName());
      }
    }
    nomes.sort(String::compareTo);
    return nomes;
  }
}
