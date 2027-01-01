package com.hortifruti.sl.hortifruti.architecture;

import static com.tngtech.archunit.base.DescribedPredicate.describe;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.methods;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noMethods;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.hortifruti.sl.hortifruti.architecture.negativo.ServicoFalsoQueDependeDeConfiguracao;
import com.hortifruti.sl.hortifruti.architecture.negativo.ServicoFalsoQueDependeDeConfiguracao.ConfiguracaoFalsa;
import com.hortifruti.sl.hortifruti.architecture.negativo.ServicoFalsoQueDependeDeConfiguracao.MapperEmLugarErrado;
import com.hortifruti.sl.hortifruti.architecture.negativo.ServicoFalsoQueDependeDeConfiguracao.TransporteFalsoQueAlcancaNegocio;
import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.lang.ArchRule;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

/**
 * Regras executáveis da Etapa 2.5: fronteiras de {@code config}, {@code websocket} e dados
 * iniciais. Todas são não-vacuas ({@code allowEmptyShould(false)}) e têm controle negativo.
 *
 * <p>O que NÃO é proibido, de propósito: Spring em geral; {@code config → repository} (os filtros
 * de segurança carregam o usuário autenticado); {@code service → config.auth.TokenConfiguration /
 * TokenHasher / HttpRequestUtils / RefreshTokenService} (primitivas de segurança compartilhadas);
 * {@code service → @ConfigurationProperties}. As regras abaixo miram dependências INVERTIDAS ou
 * responsabilidade no lugar errado.
 */
class ConfigBoundaryRulesTest {

  private static final String BASE = "com.hortifruti.sl.hortifruti";
  private static final String NEGATIVO = BASE + ".architecture.negativo";
  private static JavaClasses producao;

  @BeforeAll
  static void importar() {
    producao = ClassesDeProducao.todas();
  }

  // ----- predicados ---------------------------------------------------------------------------

  private static final DescribedPredicate<JavaClass> CONFIGURACAO_CONCRETA =
      describe(
          "são classes @Configuration",
          (JavaClass c) ->
              c.isAnnotatedWith("org.springframework.context.annotation.Configuration"));

  private static final DescribedPredicate<JavaClass> FILTRO_DE_SEGURANCA =
      describe(
          "são filtros de servlet (OncePerRequestFilter)",
          (JavaClass c) -> c.isAssignableTo("org.springframework.web.filter.OncePerRequestFilter"));

  // ----- regras parametrizadas pelo pacote alvo (reusadas pelo controle negativo) -------------

  private static ArchRule configNaoDependeDeService(String pacoteDeConfig) {
    return noClasses()
        .that()
        .resideInAPackage(pacoteDeConfig)
        .should()
        .dependOnClassesThat()
        .resideInAPackage(BASE + ".service..")
        .allowEmptyShould(false);
  }

  private static ArchRule configNaoTemServices(String pacoteDeConfig) {
    return noClasses()
        .that()
        .resideInAPackage(pacoteDeConfig)
        .should()
        .beAnnotatedWith("org.springframework.stereotype.Service")
        .allowEmptyShould(false);
  }

  private static ArchRule aplicacaoNaoDependeDeConfiguracaoConcreta(String pacoteDeAplicacao) {
    return noClasses()
        .that()
        .resideInAPackage(pacoteDeAplicacao)
        .should()
        .dependOnClassesThat(CONFIGURACAO_CONCRETA)
        .orShould()
        .dependOnClassesThat(FILTRO_DE_SEGURANCA)
        .allowEmptyShould(false);
  }

  private static ArchRule transporteSoConheceORealtime(String pacoteDeTransporte) {
    return classes()
        .that()
        .resideInAPackage(pacoteDeTransporte)
        .should()
        .onlyDependOnClassesThat()
        .resideInAnyPackage(
            pacoteDeTransporte,
            BASE + ".service.realtime..",
            "java..",
            "org.springframework..",
            "org.slf4j..",
            "lombok..",
            "jakarta.servlet..")
        .allowEmptyShould(false);
  }

  private static ArchRule mapperGlobalSoEmJacksonConfig(Class<?> dono) {
    return methods()
        .that()
        .areAnnotatedWith("org.springframework.context.annotation.Bean")
        .and()
        .haveRawReturnType(ObjectMapper.class)
        .should()
        .beDeclaredIn(dono)
        .allowEmptyShould(false);
  }

  // ----- config ---------------------------------------------------------------------------------

  @Test
  void configNaoDependeDeServices() {
    configNaoDependeDeService(BASE + ".config..").check(producao);
  }

  @Test
  void configNaoContemServices() {
    configNaoTemServices(BASE + ".config..").check(producao);
  }

  /** Fronteira transacional: lógica transacional é de aplicação, nunca de {@code config}. */
  private static ArchRule configNaoTemLogicaTransacional(String pacoteDeConfig) {
    return noMethods()
        .that()
        .areDeclaredInClassesThat()
        .resideInAPackage(pacoteDeConfig)
        .should()
        .beAnnotatedWith("org.springframework.transaction.annotation.Transactional")
        .allowEmptyShould(false);
  }

  @Test
  void configNaoTemLogicaTransacional() {
    configNaoTemLogicaTransacional(BASE + ".config..").check(producao);
    noClasses()
        .that()
        .resideInAPackage(BASE + ".config..")
        .should()
        .beAnnotatedWith("org.springframework.transaction.annotation.Transactional")
        .allowEmptyShould(false)
        .check(producao);
  }

  @Test
  void aplicacaoNaoDependeDeConfiguracaoConcretaNemDeFiltrosDeSeguranca() {
    // Exceção ÚNICA e justificada: AsyncExecutorConfig só fornece as CONSTANTES com os nomes dos
    // executores usados em @Async("...") — não é injeção nem chamada à configuração.
    for (String pacote :
        new String[] {BASE + ".service..", BASE + ".controller..", BASE + ".integration.."}) {
      noClasses()
          .that()
          .resideInAPackage(pacote)
          .should()
          .dependOnClassesThat(
              CONFIGURACAO_CONCRETA.and(
                  describe(
                      "não são AsyncExecutorConfig",
                      (JavaClass c) -> !c.getSimpleName().equals("AsyncExecutorConfig"))))
          .orShould()
          .dependOnClassesThat(FILTRO_DE_SEGURANCA)
          .allowEmptyShould(false)
          .check(producao);
    }
  }

  @Test
  void configuracoesDeVerdadeExistemEmConfig() {
    // Garantia de não-vacuidade dos predicados: há @Configuration e filtros em config.
    assertThat(
            producao.stream()
                .filter(c -> c.getPackageName().startsWith(BASE + ".config"))
                .filter(c -> CONFIGURACAO_CONCRETA.test(c))
                .map(JavaClass::getSimpleName)
                .collect(Collectors.toSet()))
        .contains(
            "SecurityConfig", "JacksonConfig", "RealtimeWebSocketConfig", "AsyncExecutorConfig");
    assertThat(
            producao.stream()
                .filter(c -> c.getPackageName().startsWith(BASE + ".config"))
                .filter(c -> FILTRO_DE_SEGURANCA.test(c))
                .map(JavaClass::getSimpleName)
                .collect(Collectors.toSet()))
        .contains("SecurityFilter", "DeviceTokenAuthFilter", "RateLimitingFilter");
  }

  /**
   * A inversão de dependência do filtro de dispositivo: config define a porta, service implementa.
   */
  @Test
  void filtroDeDispositivoDependeDaPortaENaoDoServiceConcreto() {
    noClasses()
        .that()
        .haveFullyQualifiedName(BASE + ".config.auth.DeviceTokenAuthFilter")
        .should()
        .dependOnClassesThat()
        .haveFullyQualifiedName(BASE + ".service.device.DispositivoVinculadoService")
        .allowEmptyShould(false)
        .check(producao);
    classes()
        .that()
        .haveFullyQualifiedName(BASE + ".service.device.DispositivoVinculadoService")
        .should()
        .implement(BASE + ".config.auth.DeviceTokenValidator")
        .allowEmptyShould(false)
        .check(producao);
  }

  // ----- Jackson --------------------------------------------------------------------------------

  @Test
  void objectMapperGlobalEDeclaradoUmaUnicaVezEmConfigJacksonConfig() {
    Class<?> dono;
    try {
      dono = Class.forName(BASE + ".config.JacksonConfig");
    } catch (ClassNotFoundException e) {
      throw new AssertionError(e);
    }
    mapperGlobalSoEmJacksonConfig(dono).check(producao);
  }

  /**
   * Etapa 7: o código próprio usa Jackson 3 ({@code tools.jackson}). Do Jackson 2 só as anotações
   * ({@code com.fasterxml.jackson.annotation}, pacote oficial também do Jackson 3). O Jackson 2
   * continua no classpath apenas como transitivo de java-jwt e sendgrid-java.
   */
  private static ArchRule semJackson2DatabindNemCore() {
    return noClasses()
        .should()
        .dependOnClassesThat()
        .resideInAnyPackage("com.fasterxml.jackson.databind..", "com.fasterxml.jackson.core..")
        .allowEmptyShould(false);
  }

  @Test
  void codigoProprioNaoUsaJackson2DatabindNemCore() {
    semJackson2DatabindNemCore().check(producao);
    semJackson2DatabindNemCore().check(new ClassFileImporter().importPackages(BASE + ".."));
  }

  @Test
  void controleNegativoJackson2() {
    // JWTParser (java-jwt) usa o ObjectMapper do Jackson 2: a regra tem de reprovar
    JavaClasses jwt = new ClassFileImporter().importPackages("com.auth0.jwt.impl");
    assertThrows(AssertionError.class, () -> semJackson2DatabindNemCore().check(jwt));
  }

  // ----- WebSocket / realtime -------------------------------------------------------------------

  @Test
  void transporteWebSocketSoConheceORealtime() {
    transporteSoConheceORealtime(BASE + ".websocket..").check(producao);
  }

  @Test
  void ninguemDoNegocioDependeDoTransporteWebSocket() {
    noClasses()
        .that()
        .resideInAnyPackage(
            BASE + ".service..",
            BASE + ".controller..",
            BASE + ".model..",
            BASE + ".repository..",
            BASE + ".dto..",
            BASE + ".integration..")
        .should()
        .dependOnClassesThat()
        .resideInAPackage(BASE + ".websocket..")
        .allowEmptyShould(false)
        .check(producao);
  }

  @Test
  void soAConfigDoRealtimeLigaOTransporteWebSocket() {
    noClasses()
        .that()
        .resideInAPackage(BASE + ".config..")
        .and()
        .resideOutsideOfPackage(BASE + ".config.realtime..")
        .should()
        .dependOnClassesThat()
        .resideInAPackage(BASE + ".websocket..")
        .allowEmptyShould(false)
        .check(producao);
  }

  // ----- dados iniciais -------------------------------------------------------------------------

  @Test
  void dadosIniciaisSaoFolhaNinguemDependeDeles() {
    noClasses()
        .that()
        .resideOutsideOfPackage(BASE + ".service.bootstrap..")
        .should()
        .dependOnClassesThat()
        .resideInAPackage(BASE + ".service.bootstrap..")
        .allowEmptyShould(false)
        .check(producao);
  }

  @Test
  void naoHaMaisInicializadorDeDadosEmConfig() {
    noClasses()
        .that()
        .resideInAPackage(BASE + ".config..")
        .should()
        .implement("org.springframework.boot.CommandLineRunner")
        .andShould()
        .dependOnClassesThat()
        .resideInAPackage(BASE + ".repository..")
        .allowEmptyShould(false)
        .check(producao);
  }

  // ----- controles negativos --------------------------------------------------------------------

  /** As mesmas regras precisam FALHAR diante de uma violação real: prova de não-vacuidade. */
  @Test
  void regrasDetectamViolacoes() {
    JavaClasses fake =
        new ClassFileImporter()
            .importClasses(
                ServicoFalsoQueDependeDeConfiguracao.class,
                ConfiguracaoFalsa.class,
                TransporteFalsoQueAlcancaNegocio.class,
                MapperEmLugarErrado.class);

    assertThrows(
        AssertionError.class, () -> configNaoDependeDeService(NEGATIVO + "..").check(fake));
    assertThrows(AssertionError.class, () -> configNaoTemServices(NEGATIVO + "..").check(fake));
    assertThrows(
        AssertionError.class, () -> configNaoTemLogicaTransacional(NEGATIVO + "..").check(fake));
    assertThrows(
        AssertionError.class,
        () -> aplicacaoNaoDependeDeConfiguracaoConcreta(NEGATIVO + "..").check(fake));
    assertThrows(
        AssertionError.class, () -> transporteSoConheceORealtime(NEGATIVO + "..").check(fake));
    assertThrows(
        AssertionError.class,
        () ->
            mapperGlobalSoEmJacksonConfig(ServicoFalsoQueDependeDeConfiguracao.class).check(fake));
  }
}
