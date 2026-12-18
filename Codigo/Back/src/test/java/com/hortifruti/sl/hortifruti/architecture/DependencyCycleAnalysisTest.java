package com.hortifruti.sl.hortifruti.architecture;

import static org.assertj.core.api.Assertions.assertThat;

import com.tngtech.archunit.core.domain.Dependency;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * Análise INDEPENDENTE de ciclos (Etapa 2.5): não usa {@code slices()} do ArchUnit nem a contagem
 * global do ARCH-02 (que não prova ausência de ciclos). Constrói o grafo de dependências entre
 * "domínios" a partir do bytecode e calcula componentes fortemente conectados (Tarjan). Um
 * componente com mais de um domínio é um ciclo.
 *
 * <p>Domínio = o subpacote de negócio, igual em todas as camadas (ex.: {@code service.purchase},
 * {@code controller.purchase}, {@code model.purchase}... = "purchase"). Classes direto na raiz de
 * uma camada, e pacotes técnicos ({@code config}, {@code util}, {@code tools}), são excluídos: são
 * base compartilhada, não domínios. O {@code websocket} entra como domínio próprio para provar que
 * o transporte não fecha ciclo com {@code realtime}.
 */
class DependencyCycleAnalysisTest {

  private static final String BASE = "com.hortifruti.sl.hortifruti";
  private static final Set<String> CAMADAS =
      Set.of("controller", "service", "repository", "model", "dto", "mapper", "exception");
  private static JavaClasses classes;

  @BeforeAll
  static void importar() {
    classes =
        new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
            .importPackages(BASE);
  }

  static String dominio(JavaClass c) {
    String pkg = c.getPackageName();
    if (!pkg.startsWith(BASE + ".")) {
      return null;
    }
    String[] partes = pkg.substring(BASE.length() + 1).split("\\.");
    if (partes.length >= 2 && CAMADAS.contains(partes[0])) {
      return partes[1];
    }
    if (partes[0].equals("integration") && partes.length >= 2) {
      return null; // integrações são folhas por regra própria (IntegrationBoundaryRulesTest)
    }
    if (partes[0].equals("websocket")) {
      return "websocket";
    }
    return null;
  }

  static Map<String, Set<String>> grafo(JavaClasses classes) {
    Map<String, Set<String>> g = new TreeMap<>();
    for (JavaClass origem : classes) {
      String de = dominio(origem);
      if (de == null) {
        continue;
      }
      g.computeIfAbsent(de, k -> new TreeSet<>());
      for (Dependency d : origem.getDirectDependenciesFromSelf()) {
        String para = dominio(d.getTargetClass());
        if (para != null && !para.equals(de)) {
          g.get(de).add(para);
          g.computeIfAbsent(para, k -> new TreeSet<>());
        }
      }
    }
    return g;
  }

  /** Tarjan iterativo-recursivo (grafo pequeno, dezenas de nós). */
  static List<List<String>> componentesFortementeConectados(Map<String, Set<String>> g) {
    Map<String, Integer> indice = new HashMap<>();
    Map<String, Integer> low = new HashMap<>();
    Deque<String> pilha = new ArrayDeque<>();
    Set<String> naPilha = new TreeSet<>();
    List<List<String>> resultado = new ArrayList<>();
    int[] contador = {0};
    for (String v : g.keySet()) {
      if (!indice.containsKey(v)) {
        visitar(v, g, indice, low, pilha, naPilha, resultado, contador);
      }
    }
    return resultado;
  }

  private static void visitar(
      String v,
      Map<String, Set<String>> g,
      Map<String, Integer> indice,
      Map<String, Integer> low,
      Deque<String> pilha,
      Set<String> naPilha,
      List<List<String>> resultado,
      int[] contador) {
    indice.put(v, contador[0]);
    low.put(v, contador[0]);
    contador[0]++;
    pilha.push(v);
    naPilha.add(v);
    for (String w : g.getOrDefault(v, Set.of())) {
      if (!indice.containsKey(w)) {
        visitar(w, g, indice, low, pilha, naPilha, resultado, contador);
        low.put(v, Math.min(low.get(v), low.get(w)));
      } else if (naPilha.contains(w)) {
        low.put(v, Math.min(low.get(v), indice.get(w)));
      }
    }
    if (low.get(v).equals(indice.get(v))) {
      List<String> comp = new ArrayList<>();
      String w;
      do {
        w = pilha.pop();
        naPilha.remove(w);
        comp.add(w);
      } while (!w.equals(v));
      Collections.sort(comp);
      resultado.add(comp);
    }
  }

  @Test
  void grafoNaoEhVazioEContemOsModulosCriticos() {
    Map<String, Set<String>> g = grafo(classes);
    assertThat(g.keySet())
        .contains(
            "purchase",
            "realtime",
            "backup",
            "googleauth",
            "notification",
            "scheduler",
            "websocket",
            "invoice",
            "billet",
            "device",
            "user");
    assertThat(g.get("websocket")).containsExactly("realtime");
  }

  @Test
  void naoHaCicloEntreDominios() {
    List<List<String>> ciclos =
        componentesFortementeConectados(grafo(classes)).stream().filter(c -> c.size() > 1).toList();
    assertThat(ciclos).as("componentes fortemente conectados com mais de um domínio").isEmpty();
  }

  @Test
  void analiseDetectaCicloSintetico() {
    // Controle negativo: o mesmo algoritmo precisa achar um ciclo A -> B -> C -> A.
    Map<String, Set<String>> g = new TreeMap<>();
    g.put("A", Set.of("B"));
    g.put("B", Set.of("C"));
    g.put("C", Set.of("A", "D"));
    g.put("D", Set.of());
    List<List<String>> ciclos =
        componentesFortementeConectados(g).stream().filter(c -> c.size() > 1).toList();
    assertThat(ciclos).containsExactly(List.of("A", "B", "C"));
  }
}
