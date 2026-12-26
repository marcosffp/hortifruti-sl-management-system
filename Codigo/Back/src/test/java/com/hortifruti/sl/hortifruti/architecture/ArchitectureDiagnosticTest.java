package com.hortifruti.sl.hortifruti.architecture;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.methods;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.JavaAccess;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.domain.JavaMethod;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.lang.ArchCondition;
import com.tngtech.archunit.lang.ConditionEvents;
import com.tngtech.archunit.lang.EvaluationResult;
import com.tngtech.archunit.lang.SimpleConditionEvent;
import com.tngtech.archunit.library.dependencies.SliceAssignment;
import com.tngtech.archunit.library.dependencies.SliceIdentifier;
import com.tngtech.archunit.library.dependencies.SlicesRuleDefinition;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * ARCHUNIT: RELATÓRIO + TETOS EXECUTÁVEIS (Etapa 0 → consolidado na Etapa 2.6).
 *
 * <p>Gera o relatório de métricas ARCH-01..13 e, desde a Etapa 2.6, FALHA se qualquer regra passar
 * do seu teto: 0 para todas, exceto ARCH-07 (tipos HTTP em services) e ARCH-08 (clientes de
 * integração usados pelo domínio dono), cujos tetos são os valores finais justificados no relatório
 * da Etapa 2 ({@link #TETOS}). Os tetos só podem diminuir.
 *
 * <p>Saída: {@code target/archunit-report/ARCHUNIT_REPORT.md} (resumo e amostra de violações) e
 * {@code target/archunit-report/ARCHUNIT_REPORT_FULL.txt} (todas as violações).
 *
 * <p>Para uso futuro (Etapa 2+): {@code -Darchunit.enforce=true} transforma violações em falha. O
 * padrão é {@code false} e NÃO deve ser ligado no CI enquanto houver violações preexistentes.
 *
 * <p>Limitação: ArchUnit analisa dependências ESTÁTICAS de bytecode (campos, chamadas, herança,
 * anotações). Não enxerga chamadas por reflexão, proxies nem fluxo transitivo.
 */
class ArchitectureDiagnosticTest {

  private static final String BASE = "com.hortifruti.sl.hortifruti";
  private static final int AMOSTRA_POR_REGRA = 25;
  private static final Set<String> CAMADAS =
      Set.of("controller", "service", "repository", "model", "dto", "mapper", "exception");

  private record Resultado(String id, String descricao, String achado, EvaluationResult result) {
    List<String> detalhes() {
      return result.getFailureReport().getDetails().stream().map(String::trim).toList();
    }

    boolean violada() {
      return result.hasViolation();
    }
  }

  // ---------------------------------------------------------------------------------------------
  // Atribuições de "fatia" (módulo)
  // ---------------------------------------------------------------------------------------------

  /** Fatia = domínio dentro de {@code service} (ex.: purchase, invoice, billet). */
  private static final SliceAssignment DOMINIO_DE_SERVICE =
      new SliceAssignment() {
        @Override
        public String getDescription() {
          return "domínio de service.<domínio>";
        }

        @Override
        public SliceIdentifier getIdentifierOf(JavaClass c) {
          String prefixo = BASE + ".service.";
          if (!c.getPackageName().startsWith(prefixo)) {
            return SliceIdentifier.ignore();
          }
          String resto = c.getPackageName().substring(prefixo.length());
          return SliceIdentifier.of(resto.split("\\.")[0]);
        }
      };

  /**
   * Fatia = domínio atravessando as camadas controller/service/repository/model/dto/mapper/
   * exception (ex.: {@code controller.purchase}, {@code service.purchase}, {@code model.purchase} →
   * "purchase"). {@code config} e classes sem sub-pacote de domínio ficam fora.
   */
  private static final SliceAssignment DOMINIO_ENTRE_CAMADAS =
      new SliceAssignment() {
        @Override
        public String getDescription() {
          return "domínio atravessando as camadas";
        }

        @Override
        public SliceIdentifier getIdentifierOf(JavaClass c) {
          if (!c.getPackageName().startsWith(BASE + ".")) {
            return SliceIdentifier.ignore();
          }
          String[] partes = c.getPackageName().substring(BASE.length() + 1).split("\\.");
          if (partes.length < 2 || !CAMADAS.contains(partes[0])) {
            return SliceIdentifier.ignore();
          }
          return SliceIdentifier.of(partes[1]);
        }
      };

  // ---------------------------------------------------------------------------------------------
  // Condição: método @Transactional chamando diretamente cliente HTTP externo
  // ---------------------------------------------------------------------------------------------

  private static boolean ehTransacional(JavaMethod m) {
    return m.isAnnotatedWith("org.springframework.transaction.annotation.Transactional")
        || m.isAnnotatedWith("jakarta.transaction.Transactional")
        || m.getOwner().isAnnotatedWith("org.springframework.transaction.annotation.Transactional")
        || m.getOwner().isAnnotatedWith("jakarta.transaction.Transactional");
  }

  private static final Set<String> CLIENTES_EXTERNOS =
      Set.of(
          BASE + ".integration.focus.FocusNfeApiClient",
          BASE + ".integration.sicoob.BilletHttpClient",
          BASE + ".integration.bb.BBExtratoClient",
          BASE + ".integration.sicoob.SicoobExtratoClient",
          BASE + ".integration.openweather.OpenWeatherClient",
          "org.springframework.web.client.RestTemplate");

  private static final ArchCondition<JavaMethod> NAO_CHAMAR_CLIENTE_EXTERNO_DIRETAMENTE =
      new ArchCondition<>("não chamar diretamente um cliente HTTP externo") {
        @Override
        public void check(JavaMethod method, ConditionEvents events) {
          for (JavaAccess<?> acesso : method.getAccessesFromSelf()) {
            String alvo = acesso.getTarget().getOwner().getName();
            if (CLIENTES_EXTERNOS.contains(alvo) && !method.getOwner().getName().equals(alvo)) {
              events.add(
                  SimpleConditionEvent.violated(
                      method,
                      "Método "
                          + method.getFullName()
                          + " é @Transactional e chama "
                          + acesso.getTarget().getFullName()
                          + " (HTTP externo) em "
                          + acesso.getSourceCodeLocation()));
            }
          }
        }
      };

  // ---------------------------------------------------------------------------------------------
  // Regras
  // ---------------------------------------------------------------------------------------------

  private List<Resultado> avaliar(JavaClasses classes) {
    List<Resultado> r = new ArrayList<>();

    r.add(
        new Resultado(
            "ARCH-01",
            "Sem ciclos entre os domínios de service.<domínio>",
            "ARQ-02",
            SlicesRuleDefinition.slices()
                .assignedFrom(DOMINIO_DE_SERVICE)
                .should()
                .beFreeOfCycles()
                .evaluate(classes)));

    r.add(
        new Resultado(
            "ARCH-02",
            "Sem ciclos entre domínios atravessando as camadas (controller/service/repository/model/dto/mapper/exception)",
            "ARQ-02",
            SlicesRuleDefinition.slices()
                .assignedFrom(DOMINIO_ENTRE_CAMADAS)
                .should()
                .beFreeOfCycles()
                .evaluate(classes)));

    r.add(
        new Resultado(
            "ARCH-03",
            "Controllers não devem acessar o pacote repository",
            "CTR-01",
            noClasses()
                .that()
                .resideInAPackage(BASE + ".controller..")
                .should()
                .dependOnClassesThat()
                .resideInAPackage(BASE + ".repository..")
                .evaluate(classes)));

    r.add(
        new Resultado(
            "ARCH-04",
            "Controllers não devem depender de entidades JPA (@Entity)",
            "CTR-01 / CTR-02",
            noClasses()
                .that()
                .resideInAPackage(BASE + ".controller..")
                .should()
                .dependOnClassesThat(
                    DescribedPredicate.describe(
                        "são entidades JPA",
                        (JavaClass c) -> c.isAnnotatedWith("jakarta.persistence.Entity")))
                .evaluate(classes)));

    r.add(
        new Resultado(
            "ARCH-05",
            "Classes de model não devem depender de service/controller/repository/config",
            "Entidades x infraestrutura",
            noClasses()
                .that()
                .resideInAPackage(BASE + ".model..")
                .should()
                .dependOnClassesThat()
                .resideInAnyPackage(
                    BASE + ".service..",
                    BASE + ".controller..",
                    BASE + ".repository..",
                    BASE + ".config..")
                .evaluate(classes)));

    r.add(
        new Resultado(
            "ARCH-06",
            "Classes de model não devem depender de web/HTTP/clientes (org.springframework.web/http)",
            "Entidades x infraestrutura",
            noClasses()
                .that()
                .resideInAPackage(BASE + ".model..")
                .should()
                .dependOnClassesThat()
                .resideInAnyPackage("org.springframework.web..", "org.springframework.http..")
                .evaluate(classes)));

    r.add(
        new Resultado(
            "ARCH-07",
            "Services não devem depender de org.springframework.http (ResponseEntity/HttpHeaders)",
            "AUD-032",
            noClasses()
                .that()
                .resideInAPackage(BASE + ".service..")
                .should()
                .dependOnClassesThat()
                .resideInAPackage("org.springframework.http..")
                .evaluate(classes)));

    r.add(
        new Resultado(
            "ARCH-08",
            "Services não devem depender dos clientes concretos de integração (FocusNfe, Billet*, BB*, Sicoob*, OpenWeather) — medido em integration.* desde a Etapa 2.3 (antes: config.*)",
            "ARQ-04",
            noClasses()
                .that()
                .resideInAPackage(BASE + ".service..")
                .should()
                .dependOnClassesThat(
                    DescribedPredicate.describe(
                        "são clientes de integração em config",
                        (JavaClass c) ->
                            c.getName().equals(BASE + ".integration.focus.FocusNfeApiClient")
                                || c.getPackageName().equals(BASE + ".integration.sicoob")
                                || c.getPackageName().equals(BASE + ".integration.bb")
                                || c.getPackageName().equals(BASE + ".integration.openweather")))
                .evaluate(classes)));

    r.add(
        new Resultado(
            "ARCH-09",
            "service.purchase (núcleo) não deve depender de service.invoice nem de service.billet",
            "ARQ-02",
            noClasses()
                .that()
                .resideInAPackage(BASE + ".service.purchase..")
                .should()
                .dependOnClassesThat()
                .resideInAnyPackage(BASE + ".service.invoice..", BASE + ".service.billet..")
                .evaluate(classes)));

    r.add(
        new Resultado(
            "ARCH-10",
            "service.storage (infraestrutura) não deve depender de model/repository de domínios de negócio",
            "STO-01",
            noClasses()
                .that()
                .resideInAPackage(BASE + ".service.storage..")
                .should()
                .dependOnClassesThat()
                .resideInAnyPackage(
                    BASE + ".model.finance..",
                    BASE + ".model.invoice..",
                    BASE + ".model.purchase..",
                    BASE + ".model.billet..",
                    BASE + ".repository.finance..",
                    BASE + ".repository.invoice..",
                    BASE + ".repository.purchase..",
                    BASE + ".repository.billet..")
                .evaluate(classes)));

    r.add(
        new Resultado(
            "ARCH-11",
            "config não deve depender de service..",
            "AUD-039",
            noClasses()
                .that()
                .resideInAPackage(BASE + ".config..")
                .should()
                .dependOnClassesThat()
                .resideInAPackage(BASE + ".service..")
                .evaluate(classes)));

    r.add(
        new Resultado(
            "ARCH-12",
            "Métodos @Transactional não devem chamar diretamente clientes HTTP externos (apenas chamadas DIRETAS; sem fluxo transitivo)",
            "ARQ-01 / AUD-012",
            methods()
                .that(
                    DescribedPredicate.describe(
                        "são @Transactional (Spring ou jakarta) em service/config",
                        (JavaMethod m) ->
                            ehTransacional(m)
                                && (m.getOwner().getPackageName().startsWith(BASE + ".service")
                                    || m.getOwner().getPackageName().startsWith(BASE + ".config"))))
                .should(NAO_CHAMAR_CLIENTE_EXTERNO_DIRETAMENTE)
                .evaluate(classes)));

    r.add(
        new Resultado(
            "ARCH-13",
            "Não misturar jakarta.transaction.Transactional com a do Spring",
            "TRX-07",
            classes()
                .should(
                    new ArchCondition<JavaClass>("não usar jakarta.transaction.Transactional") {
                      @Override
                      public void check(JavaClass c, ConditionEvents events) {
                        boolean usa =
                            c.isAnnotatedWith("jakarta.transaction.Transactional")
                                || c.getMethods().stream()
                                    .anyMatch(
                                        m ->
                                            m.isAnnotatedWith("jakarta.transaction.Transactional"));
                        if (usa) {
                          events.add(
                              SimpleConditionEvent.violated(
                                  c, c.getName() + " usa jakarta.transaction.Transactional"));
                        }
                      }
                    })
                .evaluate(
                    classes.that(
                        DescribedPredicate.describe(
                            "em service/config",
                            (JavaClass c) ->
                                c.getPackageName().startsWith(BASE + ".service")
                                    || c.getPackageName().startsWith(BASE + ".config"))))));

    return r;
  }

  // ---------------------------------------------------------------------------------------------
  // Teste (nunca falha por violação, a menos que -Darchunit.enforce=true)
  // ---------------------------------------------------------------------------------------------

  /**
   * Tetos finais da Etapa 2.6. ARCH-07: só BilletQuery/BilletValidation. ARCH-08: ver relatório.
   */
  static final java.util.Map<String, Integer> TETOS =
      java.util.Map.of("ARCH-07", 11, "ARCH-08", 71);

  static int teto(String id) {
    return TETOS.getOrDefault(id, 0);
  }

  @Test
  void geraRelatorioDiagnostico() throws IOException {
    JavaClasses classes =
        new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_JARS)
            .importPackages(BASE);
    assertThat(classes.size()).as("classes de produção importadas").isGreaterThan(300);

    List<Resultado> resultados = avaliar(classes);

    Path dir = Path.of("target", "archunit-report");
    Files.createDirectories(dir);

    StringBuilder md = new StringBuilder();
    md.append("# Relatório ArchUnit (modo diagnóstico)\n\n");
    md.append("Classes de produção analisadas: ").append(classes.size()).append("\n\n");
    md.append("| Regra | Achado relacionado | Violações | Descrição |\n|---|---|---:|---|\n");
    StringBuilder full = new StringBuilder();
    for (Resultado res : resultados) {
      int n = res.violada() ? res.detalhes().size() : 0;
      md.append("| ")
          .append(res.id())
          .append(" | ")
          .append(res.achado())
          .append(" | ")
          .append(n)
          .append(" | ")
          .append(res.descricao())
          .append(" |\n");
      System.out.printf(
          "[ArchUnit-diagnostico] %s violacoes=%d  %s%n", res.id(), n, res.descricao());
    }
    md.append("\n");
    for (Resultado res : resultados) {
      md.append("## ").append(res.id()).append(" — ").append(res.descricao()).append("\n\n");
      full.append("=== ").append(res.id()).append(" — ").append(res.descricao()).append(" ===\n");
      if (!res.violada()) {
        md.append("Sem violações.\n\n");
        full.append("Sem violações.\n\n");
        continue;
      }
      List<String> det = res.detalhes();
      md.append("Violações: **")
          .append(det.size())
          .append("** (amostra de até ")
          .append(AMOSTRA_POR_REGRA)
          .append(")\n\n```\n");
      det.stream().limit(AMOSTRA_POR_REGRA).forEach(l -> md.append(l).append('\n'));
      md.append("```\n\n");
      det.forEach(l -> full.append(l).append('\n'));
      full.append('\n');
    }
    Files.writeString(dir.resolve("ARCHUNIT_REPORT.md"), md.toString());
    Files.writeString(dir.resolve("ARCHUNIT_REPORT_FULL.txt"), full.toString());

    assertThat(dir.resolve("ARCHUNIT_REPORT.md")).exists();

    for (Resultado res : resultados) {
      int n = res.violada() ? res.detalhes().size() : 0;
      assertThat(n)
          .as("%s — %s (teto %d)", res.id(), res.descricao(), teto(res.id()))
          .isLessThanOrEqualTo(teto(res.id()));
    }

    if (Boolean.getBoolean("archunit.enforce")) {
      List<String> violadas =
          resultados.stream().filter(Resultado::violada).map(Resultado::id).toList();
      assertThat(violadas).as("regras violadas (archunit.enforce=true)").isEmpty();
    }
  }

  /**
   * Controle negativo: um teto menor que o medido (ARCH-08 = 71) PRECISA fazer a checagem falhar.
   */
  @Test
  void tetoMenorQueOMedidoFalha() {
    JavaClasses classes =
        new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
            .importPackages(BASE);
    Resultado arch08 =
        avaliar(classes).stream().filter(r -> r.id().equals("ARCH-08")).findFirst().orElseThrow();
    int medido = arch08.violada() ? arch08.detalhes().size() : 0;
    assertThat(medido).isGreaterThan(0);
    assertThrows(AssertionError.class, () -> assertThat(medido).isLessThanOrEqualTo(0));
  }
}
