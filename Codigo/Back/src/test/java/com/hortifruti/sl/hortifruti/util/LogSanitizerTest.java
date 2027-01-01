package com.hortifruti.sl.hortifruti.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

import org.junit.jupiter.api.Test;

class LogSanitizerTest {

  @Test
  void neutralizaQuebrasDeLinhaEControle() {
    assertEquals(
        "ok_ERROR forjado___tab_fim", LogSanitizer.safe("ok\nERROR forjado\r\n\ttab\u0000fim"));
    assertEquals("a_b_c", LogSanitizer.safe("a\nb\rc"));
    assertEquals("a_b", LogSanitizer.safe("a\u0007b"));
  }

  @Test
  void preservaTextoSemControleEAcentos() {
    String limpo = "NF-e 123 — cancelamento não confirmado";
    assertSame(limpo, LogSanitizer.safe(limpo));
  }

  @Test
  void nuloEObjetosNaoQuebram() {
    assertEquals("null", LogSanitizer.safe(null));
    assertEquals("42", LogSanitizer.safe(42L));
  }
}
