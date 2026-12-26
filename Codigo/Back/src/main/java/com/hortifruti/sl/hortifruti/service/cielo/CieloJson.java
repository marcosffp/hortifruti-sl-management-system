package com.hortifruti.sl.hortifruti.service.cielo;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.Map;

/** JSON simples (listas de textos/mapas) para as colunas de auditoria e avisos. */
final class CieloJson {

  private static final ObjectMapper MAPPER = new ObjectMapper();

  private CieloJson() {}

  static String escrever(Object valor) {
    try {
      return MAPPER.writeValueAsString(valor);
    } catch (Exception e) {
      throw new IllegalStateException("Não foi possível serializar JSON", e);
    }
  }

  static List<Map<String, String>> lerListaDeMapas(String json) {
    if (json == null || json.isBlank()) {
      return List.of();
    }
    try {
      return MAPPER.readValue(json, new TypeReference<>() {});
    } catch (Exception e) {
      return List.of();
    }
  }
}
