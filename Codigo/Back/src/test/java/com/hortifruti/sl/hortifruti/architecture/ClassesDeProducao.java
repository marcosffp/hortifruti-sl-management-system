package com.hortifruti.sl.hortifruti.architecture;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;

/**
 * Importação ÚNICA, por JVM de teste, das classes de produção para as regras de arquitetura. Oito
 * classes de teste importavam o MESMO pacote ({@code com.hortifruti.sl.hortifruti}, sem testes)
 * cada uma por conta própria; no CI (2 vCPU) cada importação custava ≈ 1,5–2,5 s. {@link
 * JavaClasses} é imutável: compartilhar não altera nenhum veredito, só evita repetir a leitura dos
 * mesmos {@code .class}.
 */
final class ClassesDeProducao {

  private static final String BASE = "com.hortifruti.sl.hortifruti";
  private static JavaClasses todas;

  private ClassesDeProducao() {}

  static synchronized JavaClasses todas() {
    if (todas == null) {
      todas =
          new ClassFileImporter()
              .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
              .importPackages(BASE);
    }
    return todas;
  }
}
