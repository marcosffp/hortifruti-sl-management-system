package com.hortifruti.sl.hortifruti.architecture;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZonedDateTime;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * Regra EXECUTÁVEL (falha o build): o código de produção não chama {@code now()} sem fuso. O
 * servidor roda em UTC e o negócio é em America/Sao_Paulo; {@code BrazilTime.today()} depois das
 * 21h em São Paulo já devolve o dia seguinte. Use {@code BrazilTime.today()} / {@code
 * BrazilTime.now()} (ou passe um {@code ZoneId} explícito). {@code Instant.now()} é permitido: não
 * depende de fuso.
 */
class TimeZoneRulesTest {

  private static final String BASE = "com.hortifruti.sl.hortifruti";
  static JavaClasses classes;

  @BeforeAll
  static void importar() {
    classes =
        new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
            .importPackages(BASE);
  }

  @Test
  void producaoNaoUsaNowSemFuso() {
    noClasses()
        .should()
        .callMethod(LocalDate.class, "now")
        .orShould()
        .callMethod(LocalDateTime.class, "now")
        .orShould()
        .callMethod(LocalTime.class, "now")
        .orShould()
        .callMethod(ZonedDateTime.class, "now")
        .orShould()
        .callMethod(OffsetDateTime.class, "now")
        .because("o fuso da JVM (UTC em produção) não é o do negócio; use BrazilTime")
        .check(classes);
  }
}
