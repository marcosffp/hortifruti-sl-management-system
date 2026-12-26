package com.hortifruti.sl.hortifruti.service.notification.whatsapp;

import com.hortifruti.sl.hortifruti.integration.whatsapp.UltraMsgClient;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.client.RestTemplate;

/** Único ponto que conhece como o {@link WhatsAppService} é montado (muda com a extração). */
final class WhatsAppTestSupport {

  private WhatsAppTestSupport() {}

  static WhatsAppService newService(
      RestTemplate restTemplate, String token, String instanceId, String baseUrl) {
    UltraMsgClient client = new UltraMsgClient(restTemplate);
    ReflectionTestUtils.setField(client, "ultraMsgToken", token);
    ReflectionTestUtils.setField(client, "instanceId", instanceId);
    ReflectionTestUtils.setField(client, "baseUrl", baseUrl);
    WhatsAppService service = new WhatsAppService(client);
    return service;
  }
}
