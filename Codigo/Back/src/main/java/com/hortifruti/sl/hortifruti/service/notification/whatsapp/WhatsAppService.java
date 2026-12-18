package com.hortifruti.sl.hortifruti.service.notification.whatsapp;

import com.hortifruti.sl.hortifruti.exception.notification.NotificationException;
import com.hortifruti.sl.hortifruti.exception.notification.NotificationOutcomeUnknownException;
import com.hortifruti.sl.hortifruti.integration.whatsapp.UltraMsgClient;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * Canal de envio (outbound) de mensagens e documentos via WhatsApp usando a API da UltraMsg. Não há
 * processamento de mensagens recebidas do cliente — apenas envio.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class WhatsAppService {

  // DDD usado quando o número não traz nenhum indício de localidade (9 ou 8 dígitos, sem o
  // prefixo do país). Escolhido por ser o DDD da sede da empresa em BH — não é um padrão do
  // WhatsApp/UltraMsg, é só o fallback mais provável pro nosso cadastro de clientes.
  private static final String DEFAULT_DDD = "31";

  private final UltraMsgClient ultraMsgClient;

  /**
   * Formatar número de telefone brasileiro para WhatsApp Converte para formato internacional:
   * +55DDNNNNNNNNN
   */
  private String formatPhoneNumber(String phoneNumber) {
    if (phoneNumber == null || phoneNumber.trim().isEmpty()) {
      throw new IllegalArgumentException("Número de telefone não pode ser vazio");
    }

    String cleanNumber = phoneNumber.replaceAll("[^0-9]", "");

    // Se já começa com 55 (código do Brasil), assume que está correto
    if (cleanNumber.startsWith("55") && cleanNumber.length() >= 12) {
      return "+" + cleanNumber;
    }

    // Se tem 11 dígitos (DDD + número com 9), adiciona código do país
    if (cleanNumber.length() == 11) {
      return "+55" + cleanNumber;
    }

    // Se tem 10 dígitos (DDD + número sem 9), adiciona 9 e código do país
    if (cleanNumber.length() == 10) {
      String ddd = cleanNumber.substring(0, 2);
      String numero = cleanNumber.substring(2);
      return "+55" + ddd + "9" + numero;
    }

    // Se tem 9 dígitos (sem DDD), assume DEFAULT_DDD (Belo Horizonte)
    if (cleanNumber.length() == 9) {
      return "+55" + DEFAULT_DDD + cleanNumber;
    }

    // Se tem 8 dígitos (sem DDD e sem 9), adiciona 9 e assume DEFAULT_DDD
    if (cleanNumber.length() == 8) {
      return "+55" + DEFAULT_DDD + "9" + cleanNumber;
    }

    throw new IllegalArgumentException(
        "Formato de número de telefone não reconhecido: " + phoneNumber);
  }

  /**
   * Formata o número ANTES de qualquer chamada ao provedor: número inválido é falha CONFIRMADA
   * (nada foi enviado), e não resultado desconhecido.
   */
  private String formatOrReject(String phoneNumber) {
    try {
      return formatPhoneNumber(phoneNumber);
    } catch (IllegalArgumentException e) {
      throw new NotificationException(
          "Número de WhatsApp inválido para " + phoneNumber + ": " + e.getMessage());
    }
  }

  public boolean sendTextMessage(String phoneNumber, String message) {
    String formattedPhone = formatOrReject(phoneNumber);
    try {
      return ultraMsgClient.sendChat(formattedPhone, message).successful();
    } catch (Exception e) {
      log.error("Erro ao enviar mensagem WhatsApp para {}", phoneNumber, e);
      // A chamada ao provedor saiu: sem resposta confiável, a mensagem pode ter sido entregue.
      throw new NotificationOutcomeUnknownException(
          "Erro ao enviar mensagem WhatsApp para "
              + phoneNumber
              + " (o envio pode ter ocorrido): "
              + e.getMessage(),
          e);
    }
  }

  public boolean sendDocument(
      String phoneNumber, String message, byte[] document, String fileName) {
    String formattedPhone = formatOrReject(phoneNumber);
    UltraMsgClient.Result result;
    try {
      result = ultraMsgClient.sendDocument(formattedPhone, message, document, fileName);
    } catch (Exception e) {
      log.error("Erro ao enviar documento WhatsApp para {}", phoneNumber, e);
      throw new NotificationOutcomeUnknownException(
          "Erro ao enviar documento WhatsApp para "
              + phoneNumber
              + " (o envio pode ter ocorrido): "
              + e.getMessage(),
          e);
    }

    if (result.hasError()) {
      // O provedor RESPONDEU recusando: falha confirmada deste documento.
      throw new NotificationException(
          "Erro ao enviar documento WhatsApp para " + phoneNumber + ": " + result.body());
    }

    return result.successful();
  }

  public boolean sendMultipleDocuments(
      String phoneNumber, String message, List<byte[]> documents, List<String> fileNames) {

    if (documents == null || fileNames == null) {
      throw new NotificationException("Listas de documentos ou nomes são nulas!");
    }

    if (documents.isEmpty()) {
      throw new NotificationException("Lista de documentos está vazia!");
    }

    if (documents.size() != fileNames.size()) {
      throw new NotificationException("Listas de documentos e nomes têm tamanhos diferentes!");
    }

    boolean allSent = sendTextMessage(phoneNumber, message);
    // O texto já foi entregue: qualquer falha DEPOIS disso deixa o envio parcialmente concluído.
    boolean anyDelivered = allSent;

    for (int i = 0; i < documents.size(); i++) {

      boolean sent;
      try {
        sent =
            sendDocument(
                phoneNumber, "Documento: " + fileNames.get(i), documents.get(i), fileNames.get(i));
      } catch (NotificationOutcomeUnknownException e) {
        throw e;
      } catch (NotificationException e) {
        if (anyDelivered) {
          throw new NotificationOutcomeUnknownException(
              "Envio de WhatsApp interrompido: parte das mensagens já foi entregue. "
                  + e.getMessage(),
              e);
        }
        throw e;
      }

      anyDelivered = anyDelivered || sent;
      if (!sent) {
        allSent = false;
      }

      // Delay de 2 segundos entre documentos para evitar rate limit
      if (i < documents.size() - 1) {
        try {
          Thread.sleep(2000);
        } catch (InterruptedException e) {
          Thread.currentThread().interrupt();
          throw new NotificationOutcomeUnknownException(
              "Envio de WhatsApp interrompido: parte das mensagens pode ter sido entregue. "
                  + e.getMessage(),
              e);
        }
      }
    }

    return allSent;
  }
}
