package com.hortifruti.sl.hortifruti.service.invoice;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hortifruti.sl.hortifruti.exception.invoice.InvoiceException;
import com.hortifruti.sl.hortifruti.integration.focus.FocusFile;
import com.hortifruti.sl.hortifruti.integration.focus.FocusNfeApiClient;
import com.hortifruti.sl.hortifruti.integration.focus.FocusNfeFailures;
import java.util.List;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

@Slf4j
@RequiredArgsConstructor
@Service
public class DanfeXmlService {

  private final FocusNfeApiClient focusNfeApiClient;
  private final FiscalNoteXmlStorageService fiscalNoteXmlStorageService;
  private final int COMPLETE = 1;

  private String getFilePathFromApi(String ref, String jsonPath) {
    try {
      String response = focusNfeApiClient.sendGetRequest(ref, COMPLETE);
      ObjectMapper objectMapper = new ObjectMapper();
      JsonNode rootNode = objectMapper.readTree(response);

      String status = rootNode.path("status").asText();
      if (status.contains("processando") || status.contains("pendente")) {
        throw new InvoiceException(
            "A nota fiscal ainda está sendo processada. Aguarde alguns instantes e tente novamente.");
      }

      String filePath = rootNode.path(jsonPath).asText();

      if (filePath == null || filePath.trim().isEmpty()) {
        throw new InvoiceException(
            "Arquivo ainda não disponível. A nota fiscal pode estar em processamento.");
      }

      return filePath;
    } catch (InvoiceException e) {
      throw e;
    } catch (Exception e) {
      throw new InvoiceException("Erro ao consultar arquivo com referência: " + ref, e);
    }
  }

  private String getDanfePath(String ref) {
    return getFilePathFromApi(ref, "caminho_danfe");
  }

  private String getXmlPath(String ref) {
    return getFilePathFromApi(ref, "caminho_xml_nota_fiscal");
  }

  private FiscalFileDownload downloadFileStream(
      String ref, String fileUrl, String contentType, String filePrefix) {
    try {
      byte[] fileBytes = focusNfeApiClient.downloadFile(fileUrl, FocusFile.ANY);

      if (fileBytes == null || fileBytes.length == 0) {
        throw new InvoiceException(
            "Arquivo não disponível ou vazio. A nota fiscal pode ainda estar sendo processada.");
      }

      return buildFile(fileBytes, ref, contentType, filePrefix);

    } catch (Exception e) {
      if (FocusNfeFailures.isNetworkFailure(e)) {
        throw new InvoiceException(
            "Erro de conexão ao baixar arquivo. A nota fiscal pode ainda estar sendo processada. Tente novamente em alguns instantes.",
            e);
      }
      throw new InvoiceException("Erro ao fazer download do arquivo: " + e.getMessage(), e);
    }
  }

  /** Nome exposto no {@code Content-Disposition}: {@code <prefixo>-<ref><extensão>}. */
  private FiscalFileDownload buildFile(
      byte[] fileBytes, String ref, String contentType, String filePrefix) {
    return new FiscalFileDownload(
        fileBytes, contentType, filePrefix + "-" + ref + getFileExtension(contentType));
  }

  private String getFileExtension(String contentType) {
    if (FiscalFileDownload.PDF.equals(contentType)) {
      return ".pdf";
    } else if (FiscalFileDownload.XML.equals(contentType)) {
      return ".xml";
    }
    return "";
  }

  private FiscalFileDownload downloadWithRetry(
      String ref, String fileType, String contentType, String filePrefix, int initialDelay) {

    // Delay inicial (usado apenas para DANFE logo após criação)
    if (initialDelay > 0) {
      sleep(initialDelay);
    }

    int maxRetries = 4;
    int retryDelay = 4000;

    for (int attempt = 1; attempt <= maxRetries; attempt++) {
      try {
        String filePath = "danfe".equals(fileType) ? getDanfePath(ref) : getXmlPath(ref);

        return downloadFileStream(ref, filePath, contentType, filePrefix);

      } catch (InvoiceException e) {
        if (attempt == maxRetries) {
          String errorMsg =
              "danfe".equals(fileType)
                  ? "DANFE ainda não disponível. A nota fiscal foi criada com sucesso mas ainda está sendo processada. Aguarde alguns instantes e clique em 'Ver NF' para visualizar."
                  : "XML ainda não disponível. Aguarde alguns instantes e tente novamente.";
          throw new InvoiceException(errorMsg, e);
        }

        if (e.getMessage().contains("processando") || e.getMessage().contains("não disponível")) {
          sleep(retryDelay);
          retryDelay += 1000;
        } else {
          throw e;
        }
      }
    }

    throw new InvoiceException(
        "Não foi possível baixar o "
            + fileType.toUpperCase()
            + " após "
            + maxRetries
            + " tentativas");
  }

  private void sleep(int milliseconds) {
    try {
      Thread.sleep(milliseconds);
    } catch (InterruptedException ie) {
      Thread.currentThread().interrupt();
      throw new InvoiceException("Timeout ao aguardar processamento da nota fiscal", ie);
    }
  }

  public FiscalFileDownload downloadDanfe(String ref) {
    byte[] storedDanfe = fiscalNoteXmlStorageService.getDanfeContent(ref);
    if (storedDanfe != null && storedDanfe.length > 0) {
      return buildFile(storedDanfe, ref, FiscalFileDownload.PDF, "danfe");
    }

    FiscalFileDownload result =
        downloadWithRetry(ref, "danfe", FiscalFileDownload.PDF, "danfe", 4000);
    try {
      if (result.content() != null) {
        fiscalNoteXmlStorageService.saveDanfeIfAbsent(ref, result.content());
      }
    } catch (Exception e) {
      log.error("Falha ao salvar DANFE no banco para ref={}", ref, e);
    }
    return result;
  }

  public FiscalFileDownload downloadXml(String ref) {
    FiscalFileDownload result =
        downloadWithRetry(ref, "xml", FiscalFileDownload.XML, "nota-fiscal", 0);
    try {
      if (result.content() != null) {
        fiscalNoteXmlStorageService.saveIfAbsent(ref, result.content());
      }
    } catch (Exception e) {
      log.error("Falha ao salvar XML no banco para ref={}", ref, e);
    }
    return result;
  }

  public List<String> getXmlPathsForPeriod(List<String> refs) {
    return refs.stream()
        .map(
            ref -> {
              try {
                return getXmlPath(ref);
              } catch (InvoiceException e) {
                log.error("Erro ao buscar caminho XML para referência: {}", ref, e);
                return null;
              }
            })
        .filter(path -> path != null)
        .collect(Collectors.toList());
  }
}
