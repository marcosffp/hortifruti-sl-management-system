package com.hortifruti.sl.hortifruti.service.invoice.tax.nfSales;

import com.hortifruti.sl.hortifruti.dto.invoice.FiscalNoteXmlExportItem;
import com.hortifruti.sl.hortifruti.service.invoice.FiscalNoteXmlStorageService;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;
import lombok.AllArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * Sources XMLs from the locally persisted {@link FiscalNoteXmlStorageService} instead of live Focus
 * NFe calls per note — the live-per-note approach silently dropped notes whenever the external API
 * call failed (timeout, "processando" status, rate limiting), causing incomplete "Exportar
 * Completo" ZIPs.
 */
@Service
@AllArgsConstructor
@Slf4j
public class NfSalesCalculator {
  /** Subpasta do pacote fiscal onde ficam os XMLs das notas canceladas. */
  public static final String CANCELLED_FOLDER = "canceladas";

  /** Subpasta do pacote fiscal onde ficam as NF-e de entrada emitidas para anular outra nota. */
  public static final String ANNULMENT_FOLDER = "anulacoes";

  private final FiscalNoteXmlStorageService fiscalNoteXmlStorageService;

  /** Caminho do XML dentro do pacote: {@code <subpasta>/ref.xml} ou só {@code ref.xml}. */
  public static String relativeEntryName(File xmlFile) {
    File parent = xmlFile.getParentFile();
    String folder = parent == null ? "" : parent.getName();
    boolean inSubfolder = CANCELLED_FOLDER.equals(folder) || ANNULMENT_FOLDER.equals(folder);
    return inSubfolder ? folder + "/" + xmlFile.getName() : xmlFile.getName();
  }

  public List<File> generateXmlFileList(LocalDate startDate, LocalDate endDate) throws IOException {
    List<FiscalNoteXmlExportItem> storedNotes =
        fiscalNoteXmlStorageService.findAllByPeriodForExport(startDate, endDate);

    Path tempDir = Files.createTempDirectory("nf-sales-xmls-");

    return storedNotes.stream()
        .map(note -> writeXmlToTempFile(folderFor(tempDir, note), note.ref()))
        .filter(Objects::nonNull)
        .collect(Collectors.toList());
  }

  /** Cancelada tem prioridade: uma anulação cancelada vai para {@code canceladas/}. */
  private Path folderFor(Path tempDir, FiscalNoteXmlExportItem note) {
    if (note.cancelled()) {
      return tempDir.resolve(CANCELLED_FOLDER);
    }
    return note.annulment() ? tempDir.resolve(ANNULMENT_FOLDER) : tempDir;
  }

  private File writeXmlToTempFile(Path tempDir, String ref) {
    try {
      byte[] xmlBytes = fiscalNoteXmlStorageService.getXmlContent(ref);
      Files.createDirectories(tempDir);
      File xmlFile = tempDir.resolve(ref + ".xml").toFile();
      try (FileOutputStream fos = new FileOutputStream(xmlFile)) {
        fos.write(xmlBytes);
      }
      return xmlFile;
    } catch (Exception e) {
      log.error("Erro ao gravar XML armazenado para ref={}: {}", ref, e.getMessage());
      return null;
    }
  }
}
