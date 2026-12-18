package com.hortifruti.sl.hortifruti.architecture;

import static org.assertj.core.api.Assertions.assertThat;

import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.domain.JavaMethod;
import com.tngtech.archunit.core.domain.JavaMethodCall;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import java.util.List;
import java.util.TreeSet;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * Regras executáveis de fronteira transacional (Etapa 2.6). Complementam o ARCH-12 (HTTP externo
 * dentro de {@code @Transactional}) com o storage R2 e com a auto-invocação de
 * {@code @Transactional}.
 *
 * <p>Limitação: ArchUnit só vê chamadas DIRETAS no bytecode (não fluxo transitivo, reflexão nem
 * proxies); por isso o inventário de R2 abaixo é exato e CONGELADO — qualquer chamada nova a R2 de
 * dentro de uma transação faz o teste falhar e exige decisão explícita.
 */
class TransactionBoundaryRulesTest {

  private static final String BASE = "com.hortifruti.sl.hortifruti";
  private static JavaClasses classes;

  @BeforeAll
  static void importar() {
    classes =
        new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
            .importPackages(BASE);
  }

  static boolean transacional(JavaMethod m) {
    return m.isAnnotatedWith("org.springframework.transaction.annotation.Transactional")
        || m.getOwner().isAnnotatedWith("org.springframework.transaction.annotation.Transactional");
  }

  /** Chamadas diretas ao {@code R2StorageService} feitas por métodos {@code @Transactional}. */
  static List<String> r2DentroDeTransacao() {
    TreeSet<String> achados = new TreeSet<>();
    for (JavaClass c : classes) {
      for (JavaMethod m : c.getMethods()) {
        if (!transacional(m)) {
          continue;
        }
        for (JavaMethodCall call : m.getMethodCallsFromSelf()) {
          if (call.getTargetOwner().getName().equals(BASE + ".service.storage.R2StorageService")) {
            achados.add(
                c.getSimpleName() + "." + m.getName() + " -> R2." + call.getTarget().getName());
          }
        }
      }
    }
    return List.copyOf(achados);
  }

  @Test
  void inventarioDeChamadasR2DentroDeTransacaoEOExatoEJustificado() {
    assertThat(r2DentroDeTransacao()).isEqualTo(INVENTARIO_ESPERADO);
  }

  static final List<String> INVENTARIO_ESPERADO = List.of();

  /**
   * Um método NÃO transacional que chama, no mesmo objeto, outro método {@code @Transactional}
   * ignora a transação (o proxy do Spring não intercepta {@code this.m()}). Em classes anotadas no
   * método, isso é um bug silencioso.
   */
  @Test
  void naoHaAutoInvocacaoDeMetodoTransacional() {
    TreeSet<String> achados = new TreeSet<>();
    for (JavaClass c : classes) {
      for (JavaMethod m : c.getMethods()) {
        if (transacional(m)) {
          continue;
        }
        for (JavaMethodCall call : m.getMethodCallsFromSelf()) {
          if (call.getTargetOwner().equals(c)
              && call.getTarget().resolveMember().filter(t -> t instanceof JavaMethod).isPresent()
              && transacional((JavaMethod) call.getTarget().resolveMember().get())
              && c.isAnnotatedWith("org.springframework.stereotype.Service")
                  | c.isAnnotatedWith("org.springframework.stereotype.Component")) {
            achados.add(
                c.getSimpleName() + "." + m.getName() + " -> this." + call.getTarget().getName());
          }
        }
      }
    }
    assertThat(achados)
        .as("auto-invocações de @Transactional (sem efeito)")
        .isEqualTo(new TreeSet<>(AUTO_INVOCACOES_CONHECIDAS));
  }

  static final List<String> AUTO_INVOCACOES_CONHECIDAS = List.of();
}
