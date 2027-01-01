package com.hortifruti.sl.hortifruti.architecture;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * Regras executáveis da Etapa 2.3: fronteira das integrações externas.
 *
 * <p>Cada integração vive em {@code integration.<fornecedor>}; os services de aplicação só falam
 * com ela pelo cliente do seu próprio domínio. As exceções abaixo são explícitas e justificadas —
 * não há regra global contra Spring nos services.
 */
class IntegrationBoundaryRulesTest {

  private static final String BASE = "com.hortifruti.sl.hortifruti";
  private static JavaClasses classes;

  @BeforeAll
  static void importar() {
    classes = ClassesDeProducao.todas();
  }

  private static DescribedPredicate<JavaClass> simpleNameIn(String... names) {
    return DescribedPredicate.describe(
        "estão na lista de exceções justificadas",
        c -> java.util.Arrays.asList(names).contains(c.getSimpleName()));
  }

  /** Cliente HTTP concreto não fica em {@code config}: configuração só define beans e políticas. */
  @Test
  void configNaoContemClientesDeIntegracao() {
    noClasses()
        .that()
        .resideInAPackage(BASE + ".config..")
        .should()
        .haveSimpleNameEndingWith("Client")
        .orShould()
        .haveSimpleNameEndingWith("ApiClient")
        .allowEmptyShould(true)
        .check(classes);
  }

  /**
   * Nenhuma classe de PRODUÇÃO (config, integration, service, controller…) usa {@code RestTemplate}
   * — marcado {@code @Deprecated(forRemoval = true)} desde o Spring Framework 7.1 — nem seu builder
   * ou customizer. Todos os clientes HTTP externos usam {@code RestClient}. A regra dos services
   * abaixo cobre só uma camada; esta impede a reintrodução em qualquer outra.
   */
  @Test
  void producaoNaoUsaRestTemplate() {
    noClasses()
        .that()
        .resideInAPackage(BASE + "..")
        .should()
        .dependOnClassesThat()
        .haveFullyQualifiedName("org.springframework.web.client.RestTemplate")
        .orShould()
        .dependOnClassesThat()
        .haveSimpleNameStartingWith("RestTemplate")
        .because("a migração para RestClient foi concluída; RestTemplate será removido do Spring")
        .allowEmptyShould(false)
        .check(classes);
  }

  /**
   * Services não usam RestClient/RestTemplate nem as exceções do cliente HTTP, salvo o fluxo de
   * boleto (decisão D-F da Etapa 2.2: fluxo T1/HTTP/T2 estabilizado na Etapa 1;
   * BilletIssue/BilletCancel classificam a causa HTTP para decidir entre rejeição definitiva e
   * desfecho incerto).
   */
  @Test
  void servicesNaoDependemDoClienteHttp() {
    noClasses()
        .that()
        .resideInAPackage(BASE + ".service..")
        .and()
        .doNotHaveSimpleName("BilletIssue")
        .and()
        .doNotHaveSimpleName("BilletCancel")
        .and()
        .doNotHaveSimpleName("BilletService")
        .should()
        .dependOnClassesThat()
        .resideInAPackage("org.springframework.web.client..")
        .because("transporte HTTP pertence a integration.* (exceção documentada: fluxo de boleto)")
        .allowEmptyShould(false)
        .check(classes);
  }

  /**
   * Nenhum service pode montar resposta/status HTTP. Etapa 2.6: as exceções caíram de 12 classes
   * para as 3 abaixo, todas do adaptador do fluxo de boleto, e cada uma por um motivo concreto:
   *
   * <ul>
   *   <li>{@code BilletQuery}/{@code BilletValidation}: interpretam o status {@code 204 No Content}
   *       do {@code BilletHttpClient.getWithResponse} (listagem/consulta). Remover isso exige tipar
   *       o contrato de listagem do Sicoob, cujas premissas S1–S5 não estão confirmadas
   *       oficialmente (ver relatório da Etapa 2).
   * </ul>
   *
   * O {@code BilletService} (façade usado por controller e outros services) já não expõe tipos
   * HTTP: devolve {@code BilletPdf}/{@code BilletCancelResult}; o controller monta a resposta.
   */
  @Test
  void servicesNaoMontamRespostaHttpForaDasExcecoesJustificadas() {
    noClasses()
        .that()
        .resideInAPackage(BASE + ".service..")
        .and()
        .doNotHaveSimpleName("BilletQuery")
        .and()
        .doNotHaveSimpleName("BilletValidation")
        .should()
        .dependOnClassesThat()
        .resideInAPackage("org.springframework.http..")
        .allowEmptyShould(false)
        .check(classes);
  }

  /** O façade de boleto e quem o consome não expõem nem recebem tipos HTTP (controle da 2.6). */
  @Test
  void facadeDeBoletoEConsumidoresNaoUsamTiposHttp() {
    noClasses()
        .that()
        .haveSimpleNameStartingWith("BilletService")
        .or()
        .haveSimpleName("PdfCreate")
        .or()
        .haveSimpleName("CombinedScoreCancellationService")
        .or()
        .haveSimpleName("IssueInvoiceWithBilletService")
        .or()
        .haveSimpleName("ExternalOperationAdminService")
        .should()
        .dependOnClassesThat()
        .resideInAPackage("org.springframework.http..")
        .allowEmptyShould(false)
        .check(classes);
  }

  /** Integração não conhece a aplicação: nada de service, controller, repository ou entidade. */
  @Test
  void integracaoNaoDependeDaAplicacao() {
    noClasses()
        .that()
        .resideInAPackage(BASE + ".integration..")
        .should()
        .dependOnClassesThat()
        .resideInAnyPackage(
            BASE + ".service..", BASE + ".controller..", BASE + ".repository..", BASE + ".model..")
        .allowEmptyShould(false)
        .check(classes);
  }

  /** Integrações de fornecedores diferentes não se conhecem (o compartilhado é config.ssl). */
  @Test
  void integracoesNaoDependemUmasDasOutras() {
    String[] fornecedores = {
      "focus", "sicoob", "bb", "gemini", "whatsapp", "openweather", "googlemaps"
    };
    for (String f : fornecedores) {
      for (String outro : fornecedores) {
        if (f.equals(outro)) {
          continue;
        }
        noClasses()
            .that()
            .resideInAPackage(BASE + ".integration." + f)
            .should()
            .dependOnClassesThat()
            .resideInAPackage(BASE + ".integration." + outro)
            .allowEmptyShould(true)
            .check(classes);
      }
    }
  }

  /** O cliente de cada fornecedor só é usado pelo domínio dono dele. */
  @Test
  void clientesSoSaoUsadosPeloDominioDono() {
    restringir("integration.focus", "service.invoice..");
    restringir("integration.sicoob", "service.billet..", "service.finance.sicoob..");
    restringir("integration.bb", "service.finance.bb..");
    restringir("integration.gemini", "service.purchase..");
    restringir("integration.whatsapp", "service.notification.whatsapp");
    restringir("integration.openweather", "service.climate");
    restringir("integration.googlemaps", "service.freight");
  }

  /** Controle negativo: a regra de dono precisa FALHAR quando o dono declarado está errado. */
  @Test
  void regraDeDonoDetectaUsoPorOutroDominio() {
    org.junit.jupiter.api.Assertions.assertThrows(
        AssertionError.class, () -> restringir("integration.focus", "service.freight"));
    org.junit.jupiter.api.Assertions.assertThrows(
        AssertionError.class, () -> restringir("integration.whatsapp", "service.climate"));
  }

  private static void restringir(String integracao, String... donos) {
    String pacote = BASE + "." + integracao;
    String[] permitidos = new String[donos.length + 1];
    permitidos[0] = pacote + "..";
    for (int i = 0; i < donos.length; i++) {
      permitidos[i + 1] = BASE + "." + donos[i];
    }
    noClasses()
        .that()
        .resideOutsideOfPackages(permitidos)
        .should()
        .dependOnClassesThat()
        .resideInAPackage(pacote + "..")
        .as("só " + String.join(", ", donos) + " usam " + integracao)
        .allowEmptyShould(false)
        .check(classes);
  }
}
