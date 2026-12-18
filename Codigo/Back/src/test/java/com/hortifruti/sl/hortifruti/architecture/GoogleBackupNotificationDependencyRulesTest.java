package com.hortifruti.sl.hortifruti.architecture;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.library.dependencies.SliceAssignment;
import com.tngtech.archunit.library.dependencies.SliceIdentifier;
import com.tngtech.archunit.library.dependencies.SlicesRuleDefinition;
import java.util.Set;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * Regras EXPLÍCITAS e executáveis (Etapa 2.1-e) para os quatro módulos {@code backup}, {@code
 * googleauth}, {@code notification} e {@code scheduler}. Independentes da contagem global do
 * ARCH-02 (cuja enumeração de ciclos não é exaustiva); cada regra proíbe um sentido de dependência
 * em QUALQUER camada ({@code controller/service/repository/model/dto/mapper/exception}).
 *
 * <h2>Dependências legítimas restantes (direção permitida)</h2>
 *
 * <ul>
 *   <li>{@code backup → googleauth}: o backup usa as credenciais Google ({@code CredentialManager},
 *       {@code DatabaseDataStoreFactory}).
 *   <li>{@code backup → scheduler}: {@code BackupService} informa o tamanho do banco via {@code
 *       DatabaseStorageMonitorService} (consulta pura, sem dependências).
 *   <li>{@code notification → googleauth}: {@code GmailApiEmailSender} usa as credenciais Google.
 *   <li>{@code notification → scheduler}: o alerta de armazenamento e o endpoint de teste usam o
 *       monitor de tamanho do banco.
 * </ul>
 *
 * Todas apontam "para baixo": {@code googleauth} e {@code scheduler} não dependem de nenhum dos
 * outros três, e {@code backup} e {@code notification} não dependem entre si. {@code
 * BackupException} vive no pacote neutro {@code exception} (como {@code DomainException}) por ser
 * lançada por backup, googleauth e pelo envio via Gmail.
 */
class GoogleBackupNotificationDependencyRulesTest {

  private static final String BASE = "com.hortifruti.sl.hortifruti";
  private static final Set<String> CAMADAS =
      Set.of("controller", "service", "repository", "model", "dto", "mapper", "exception");
  private static final Set<String> MODULOS =
      Set.of("backup", "googleauth", "notification", "scheduler");

  static JavaClasses classes;

  @BeforeAll
  static void importar() {
    classes =
        new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
            .importPackages(BASE);
  }

  private static String[] pacotes(String modulo) {
    return CAMADAS.stream().map(c -> BASE + "." + c + "." + modulo + "..").toArray(String[]::new);
  }

  private static void proibe(String origem, String... destinos) {
    for (String d : destinos) {
      noClasses()
          .that()
          .resideInAnyPackage(pacotes(origem))
          .should()
          .dependOnClassesThat()
          .resideInAnyPackage(pacotes(d))
          .because(origem + " não pode depender de " + d)
          .check(classes);
    }
  }

  @Test
  void googleauthNaoDependeDeBackupNemNotificationNemScheduler() {
    proibe("googleauth", "backup", "notification", "scheduler");
  }

  @Test
  void schedulerNaoDependeDeNenhumDosOutrosTres() {
    proibe("scheduler", "backup", "googleauth", "notification");
  }

  @Test
  void backupENotificationNaoDependemEntreSi() {
    proibe("backup", "notification");
    proibe("notification", "backup");
  }

  @Test
  void osQuatroModulosNaoFormamCicloDireto_ouIndireto() {
    SliceAssignment fatias =
        new SliceAssignment() {
          @Override
          public String getDescription() {
            return "módulo (backup/googleauth/notification/scheduler) atravessando as camadas";
          }

          @Override
          public SliceIdentifier getIdentifierOf(JavaClass c) {
            String pkg = c.getPackageName();
            if (!pkg.startsWith(BASE + ".")) {
              return SliceIdentifier.ignore();
            }
            String[] p = pkg.substring(BASE.length() + 1).split("\\.");
            if (p.length < 2 || !CAMADAS.contains(p[0]) || !MODULOS.contains(p[1])) {
              return SliceIdentifier.ignore();
            }
            return SliceIdentifier.of(p[1]);
          }
        };

    // Restrito às 4 fatias: nesse recorte o ArchUnit enumera os ciclos corretamente (provado na
    // Etapa 2.1-d, onde ele achou os 4 que a contagem global omitia).
    SlicesRuleDefinition.slices().assignedFrom(fatias).should().beFreeOfCycles().check(classes);
  }
}
