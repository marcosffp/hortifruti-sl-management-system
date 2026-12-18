package com.hortifruti.sl.hortifruti.architecture;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.hortifruti.sl.hortifruti.architecture.negativo.ControllerQueAcessaRepositorio;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.lang.ArchRule;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * Regras executáveis da Etapa 2.4 (ARCH-03/04): controllers falam HTTP e delegam a services.
 *
 * <p>Não há exceção para o usuário autenticado: o principal chega aos controllers como a interface
 * {@code model.AuthenticatedUser} (não é {@code @Entity}); {@code model.User} só aparece nos
 * services/config de autenticação.
 */
class ControllerBoundaryRulesTest {

  private static final String BASE = "com.hortifruti.sl.hortifruti";
  private static JavaClasses producao;

  @BeforeAll
  static void importar() {
    producao =
        new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
            .importPackages(BASE);
  }

  private static ArchRule semRepository(String pacote) {
    return noClasses()
        .that()
        .resideInAPackage(pacote)
        .should()
        .dependOnClassesThat()
        .resideInAPackage(BASE + ".repository..")
        .allowEmptyShould(false);
  }

  private static ArchRule semEntidade(String pacote) {
    return noClasses()
        .that()
        .resideInAPackage(pacote)
        .should()
        .dependOnClassesThat()
        .areAnnotatedWith("jakarta.persistence.Entity")
        .allowEmptyShould(false);
  }

  @Test
  void controllersNaoAcessamRepositories() {
    semRepository(BASE + ".controller..").check(producao);
  }

  @Test
  void controllersNaoDependemDeEntidadesJpa() {
    semEntidade(BASE + ".controller..").check(producao);
  }

  /** Controle negativo: as mesmas regras precisam FALHAR diante de uma violação real. */
  @Test
  void regrasDetectamViolacao() {
    JavaClasses fake = new ClassFileImporter().importClasses(ControllerQueAcessaRepositorio.class);
    String pacote = BASE + ".architecture.negativo";
    assertThrows(AssertionError.class, () -> semRepository(pacote).check(fake));
    assertThrows(AssertionError.class, () -> semEntidade(pacote).check(fake));
  }
}
