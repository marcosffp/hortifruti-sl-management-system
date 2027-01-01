package com.hortifruti.sl.hortifruti.architecture;

import static org.assertj.core.api.Assertions.assertThat;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.domain.JavaMethod;
import com.tngtech.archunit.core.domain.JavaParameter;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * Regras executáveis da Etapa 3 sobre o contrato de entrada dos controllers.
 *
 * <p>Todo {@code @RequestBody} deve ser {@code @Valid}, para que a validação estrutural (Bean
 * Validation nos DTOs) valha independentemente do frontend. Desde a Etapa 3.8 não há exceções; a
 * lista de justificados existe só para que uma exceção futura seja uma decisão explícita.
 */
class ControllerContractRulesTest {

  private static final String BASE = "com.hortifruti.sl.hortifruti";

  /** Controller#método com {@code @RequestBody} sem {@code @Valid}; deve permanecer vazia. */
  private static final List<String> SEM_VALID_JUSTIFICADOS = List.of();

  private static JavaClasses producao;

  @BeforeAll
  static void importar() {
    producao =
        new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
            .importPackages(BASE + ".controller");
  }

  private static Stream<JavaMethod> metodos() {
    return producao.stream().flatMap(c -> c.getMethods().stream());
  }

  private static boolean temAnotacao(JavaParameter p, String nome) {
    return p.getAnnotations().stream().anyMatch(a -> a.getRawType().getName().equals(nome));
  }

  @Test
  void todoRequestBodyEValidoExcetoOsJustificados() {
    List<String> semValid =
        metodos()
            .filter(
                m ->
                    m.getParameters().stream()
                        .anyMatch(
                            p ->
                                temAnotacao(
                                        p, "org.springframework.web.bind.annotation.RequestBody")
                                    && !temAnotacao(p, "jakarta.validation.Valid")))
            .map(m -> m.getOwner().getSimpleName() + "#" + m.getName())
            .sorted()
            .toList();

    assertThat(semValid).containsExactlyInAnyOrderElementsOf(SEM_VALID_JUSTIFICADOS);
  }

  @Test
  void controllersNaoDevolvemMapGenericoComoCorpoDeSucessoSalvoOsInventariados() {
    List<String> comMap =
        metodos()
            .filter(
                m ->
                    m.getRawReturnType()
                        .getName()
                        .equals("org.springframework.http.ResponseEntity"))
            .filter(m -> m.getReturnType().getName().contains("java.util.Map"))
            .filter(
                m ->
                    m.getAnnotations().stream()
                        .anyMatch(a -> a.getRawType().getSimpleName().endsWith("Mapping")))
            .map(m -> m.getOwner().getSimpleName() + "#" + m.getName())
            .sorted()
            .toList();

    // Inventário (contratos consumidos pelo front, mantidos por compatibilidade):
    // summary -> mapa status->contagem; tabelaPrecoVigente -> mapa código->preço;
    // registerClient -> {"client": ...}.
    assertThat(comMap)
        .containsExactlyInAnyOrder(
            "ExternalOperationController#summary",
            "NotaController#tabelaPrecoVigente",
            "ClientController#registerClient");
  }
}
