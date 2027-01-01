package com.hortifruti.sl.hortifruti.service.cielo;

import com.hortifruti.sl.hortifruti.support.GoldenSupport;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class CieloJsonGoldenTest {
  @Test
  void escreveELe() throws Exception {
    Map<String, String> a = new LinkedHashMap<>();
    a.put("zeta", "ç ã é");
    a.put("alfa", null);
    a.put("meio", "aspas \" e \\ barra");
    String json = CieloJson.escrever(List.of(a, Map.of()));
    GoldenSupport.check("cielo-escrever", json);
    GoldenSupport.check("cielo-ler", String.valueOf(CieloJson.lerListaDeMapas(json)));
    GoldenSupport.check(
        "cielo-ler-invalido", String.valueOf(CieloJson.lerListaDeMapas("{nao-json")));
    GoldenSupport.check("cielo-ler-vazio", String.valueOf(CieloJson.lerListaDeMapas("  ")));
  }
}
