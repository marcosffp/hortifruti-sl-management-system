package com.hortifruti.sl.hortifruti.config;

import com.hortifruti.sl.hortifruti.dto.sicoob.SicoobExtratoEnvelope;
import com.hortifruti.sl.hortifruti.model.Role;
import com.hortifruti.sl.hortifruti.support.GoldenSupport;
import java.math.BigDecimal;
import java.time.*;
import java.util.Date;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Caracterização do mapper das integrações (JacksonConfig): datas, nulos, BigDecimal, enum. */
class IntegrationMapperGoldenTest {

  record Amostra(
      LocalDate dia,
      LocalDateTime hora,
      Instant instante,
      ZonedDateTime zonada,
      Date legado,
      String nulo,
      BigDecimal valor,
      BigDecimal inteiro,
      Role papel,
      List<String> lista,
      double d,
      Long big) {}

  record Alvo(String a, List<String> itens) {}

  @Test
  void escritaELeitura() throws Exception {
    var m = new JacksonConfig().objectMapper();
    var amostra =
        new Amostra(
            LocalDate.of(2026, 12, 15),
            LocalDateTime.of(2026, 12, 15, 10, 30, 5),
            Instant.parse("2026-12-15T13:30:05Z"),
            ZonedDateTime.of(2026, 12, 15, 10, 30, 5, 0, ZoneOffset.ofHours(-3)),
            Date.from(Instant.parse("2026-12-15T13:30:05Z")),
            null,
            new BigDecimal("12.50"),
            new BigDecimal("1E+3"),
            Role.MANAGER,
            List.of("á", "b"),
            1.0d,
            9007199254740993L);
    GoldenSupport.check("mapper-escrita", m.writeValueAsString(amostra));
    GoldenSupport.check("mapper-vazio", m.writeValueAsString(new Object()));
    GoldenSupport.check(
        "mapper-envelope",
        m.writeValueAsString(
            m.readValue(
                "{\"mensagens\":[{\"x\":1}],\"resultado\":null,\"novo\":{\"y\":2}}",
                SicoobExtratoEnvelope.class)));
    GoldenSupport.check(
        "mapper-desconhecido", String.valueOf(m.readValue("{\"a\":\"1\",\"zz\":1}", Alvo.class)));
    String single;
    try {
      single = String.valueOf(m.readValue("{\"a\":\"1\",\"itens\":\"x\"}", Alvo.class));
    } catch (Exception e) {
      single = "EXC";
    }
    GoldenSupport.check("mapper-single-como-array", single);
    String data;
    try {
      data = String.valueOf(m.readValue("{\"d\":\"2026-12-15\"}", java.util.Map.class));
    } catch (Exception e) {
      data = "EXC";
    }
    GoldenSupport.check("mapper-mapa", data);
    GoldenSupport.check(
        "mapper-localdate-leitura", String.valueOf(m.readValue("\"2026-12-15\"", LocalDate.class)));
    GoldenSupport.check(
        "mapper-profundidade", String.valueOf(m.writeValueAsString(aninhado(1500)).length()));
  }

  private static Object aninhado(int n) {
    java.util.Map<String, Object> raiz = new java.util.LinkedHashMap<>();
    java.util.Map<String, Object> atual = raiz;
    for (int i = 0; i < n; i++) {
      java.util.Map<String, Object> prox = new java.util.LinkedHashMap<>();
      atual.put("n", prox);
      atual = prox;
    }
    return raiz;
  }
}
