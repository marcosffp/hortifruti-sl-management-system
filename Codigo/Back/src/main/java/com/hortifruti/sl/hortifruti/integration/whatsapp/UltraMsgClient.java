package com.hortifruti.sl.hortifruti.integration.whatsapp;

import com.hortifruti.sl.hortifruti.config.http.LegacyAccept;
import java.util.Base64;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;

/**
 * Transporte HTTP da API UltraMsg (WhatsApp): URL com instância e token, formulário urlencoded e
 * leitura do resultado. Recebe o telefone já normalizado; não decide formato de número nem o que
 * fazer com a resposta — isso é do {@code WhatsAppService}.
 *
 * <p>Falhas de transporte/HTTP propagam como as exceções do {@link RestClient}.
 */
@Component
public class UltraMsgClient {

  private final RestClient restClient;

  @Value("${ultramsg.token}")
  private String ultraMsgToken;

  @Value("${ultramsg.instance.id}")
  private String instanceId;

  @Value("${ultramsg.base.url}")
  private String baseUrl;

  public UltraMsgClient(@Qualifier("genericRestClient") RestClient restClient) {
    this.restClient = restClient;
  }

  /** Resposta da UltraMsg: {@code accepted} = HTTP 2xx; {@code body} = corpo bruto. */
  public record Result(boolean accepted, String body) {

    /** A UltraMsg sinaliza falha lógica com 2xx e um campo {@code "error"} no corpo. */
    public boolean hasError() {
      return body != null && body.contains("\"error\"");
    }

    public boolean successful() {
      return accepted && !hasError();
    }
  }

  public Result sendChat(String formattedPhone, String message) {
    MultiValueMap<String, String> body = new LinkedMultiValueMap<>();
    body.add("to", formattedPhone);
    body.add("body", message);
    return post("/messages/chat", body);
  }

  public Result sendDocument(
      String formattedPhone, String caption, byte[] document, String fileName) {
    MultiValueMap<String, String> body = new LinkedMultiValueMap<>();
    body.add("to", formattedPhone);
    body.add("filename", fileName);
    body.add("document", Base64.getEncoder().encodeToString(document));
    if (caption != null && !caption.isEmpty()) {
      body.add("caption", caption);
    }
    return post("/messages/document", body);
  }

  private Result post(String path, MultiValueMap<String, String> body) {
    String url = baseUrl + instanceId + path + "?token=" + ultraMsgToken;
    ResponseEntity<String> response =
        restClient
            .post()
            .uri(url)
            .contentType(MediaType.APPLICATION_FORM_URLENCODED)
            .accept(LegacyAccept.RESPOSTA_STRING)
            .body(body)
            .retrieve()
            .toEntity(String.class);
    return new Result(response.getStatusCode().is2xxSuccessful(), response.getBody());
  }
}
