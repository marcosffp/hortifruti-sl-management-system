package com.hortifruti.sl.hortifruti.architecture;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import org.junit.jupiter.api.Test;

/**
 * Regra executável (Etapa 2.2): as classes de REGRA de negócio extraídas dos services de purchase
 * ({@code *Rules}) não dependem de Spring, de repositórios, de HTTP, de controllers nem de
 * configuração — só de modelo, DTO de entrada e exceções de domínio. Garante que a separação "regra
 * × orquestração/persistência" não seja desfeita sem querer.
 */
class PurchaseDomainRulesIndependenceTest {

  private static final String BASE = "com.hortifruti.sl.hortifruti";

  @Test
  void classesDeRegraNaoDependemDeInfraestrutura() {
    JavaClasses classes =
        new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
            .importPackages(BASE + ".service.purchase");

    noClasses()
        .that()
        .resideInAPackage(BASE + ".service.purchase..")
        .and()
        .haveSimpleNameEndingWith("Rules")
        .should()
        .dependOnClassesThat()
        .resideInAnyPackage(
            "org.springframework..",
            "jakarta.persistence..",
            BASE + ".repository..",
            BASE + ".controller..",
            BASE + ".config..",
            BASE + ".service.storage..")
        .allowEmptyShould(false)
        .check(classes);
  }
}
