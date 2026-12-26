package com.hortifruti.sl.hortifruti.architecture;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * Regra explícita (Etapa 2.1-d), estrita e EXECUTÁVEL (falha o build): o módulo de tempo real não
 * conhece {@code purchase}. {@code purchase → realtime} continua permitido (purchase é quem produz
 * o evento); o sentido inverso é o que fechava o ciclo {@code purchase → realtime → purchase}.
 *
 * <p>É independente do {@code ArchitectureDiagnosticTest} (ARCH-02), cuja contagem global de ciclos
 * não é confiável; esta regra não depende de enumeração de ciclos.
 */
class RealtimeIndependenceTest {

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
  void realtimeNaoDependeDePurchase() {
    noClasses()
        .that()
        .resideInAnyPackage(
            BASE + ".service.realtime..",
            BASE + ".controller.realtime..",
            BASE + ".dto.realtime..",
            BASE + ".config.realtime..")
        .should()
        .dependOnClassesThat()
        .resideInAnyPackage(
            BASE + ".service.purchase..",
            BASE + ".model.purchase..",
            BASE + ".repository.purchase..",
            BASE + ".dto.purchase..",
            BASE + ".controller.purchase..",
            BASE + ".exception.purchase..")
        .check(classes);
  }
}
