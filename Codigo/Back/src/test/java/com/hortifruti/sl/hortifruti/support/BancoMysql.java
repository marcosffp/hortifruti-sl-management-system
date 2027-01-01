package com.hortifruti.sl.hortifruti.support;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import org.testcontainers.mysql.MySQLContainer;

/**
 * Banco MySQL 9.7 REAL para os testes de integração, com UM servidor (contêiner) por JVM de teste e
 * UM BANCO NOVO E VAZIO por uso.
 *
 * <p><b>Por que existe.</b> Cada classe de teste subia o seu próprio contêiner (~6,5 s cada, 11
 * classes). Subir o servidor uma vez e criar um banco por classe elimina as inicializações
 * repetidas SEM abrir mão do isolamento que importa: cada classe continua com esquema, tabelas,
 * dados e conexões próprios (nenhuma classe enxerga o banco de outra).
 *
 * <p><b>O que NÃO muda.</b> O usuário da aplicação é o mesmo de antes ({@code test}, sem
 * privilégios de administrador) e só recebe permissão sobre o SEU banco; a imagem continua sendo a
 * {@code mysql:9.7.4.1}. Configuração de servidor diferente (ex.: {@code
 * --log-bin-trust-function-creators=1}) NÃO é misturada: gera um servidor separado (um por
 * configuração distinta), porque variável global alteraria o comportamento das demais classes.
 *
 * <p><b>Ciclo de vida.</b> O servidor sobe de forma preguiçosa no primeiro uso (nada acontece sem
 * Docker: as classes são ignoradas por {@code @Testcontainers(disabledWithoutDocker = true)}) e é
 * parado por um gancho de encerramento da JVM; o Ryuk do Testcontainers o remove mesmo se a JVM
 * morrer. As classes executam em sequência (sem paralelismo do JUnit); cada uma fecha o seu
 * contexto Spring antes de a próxima começar.
 */
public final class BancoMysql {

  private static final String IMAGEM = "mysql:9.7.4.1";
  private static final Map<String, MySQLContainer> SERVIDORES = new ConcurrentHashMap<>();
  private static final AtomicInteger SEQUENCIA = new AtomicInteger();

  private final List<String> comandoDoServidor;
  private MySQLContainer servidor;
  private String nome;

  private BancoMysql(List<String> comandoDoServidor) {
    this.comandoDoServidor = comandoDoServidor;
  }

  /** Banco novo no servidor padrão (criado só no primeiro acesso). */
  public static BancoMysql novo() {
    return new BancoMysql(List.of());
  }

  /**
   * Banco novo num servidor com parâmetros próprios de inicialização. Mesmos parâmetros = mesmo
   * servidor.
   */
  public static BancoMysql novoComServidor(String... comandoDoServidor) {
    return new BancoMysql(List.of(comandoDoServidor));
  }

  private static MySQLContainer servidor(List<String> comando) {
    return SERVIDORES.computeIfAbsent(
        String.join(" ", comando),
        chave -> {
          MySQLContainer c = new MySQLContainer(IMAGEM);
          if (!comando.isEmpty()) {
            c.withCommand(comando.toArray(String[]::new));
          }
          c.start();
          Runtime.getRuntime().addShutdownHook(new Thread(c::stop, "bancomysql-stop"));
          return c;
        });
  }

  private synchronized void garantir() {
    if (nome != null) {
      return;
    }
    servidor = servidor(comandoDoServidor);
    String novo = "hf_" + SEQUENCIA.incrementAndGet();
    try (Connection c =
            DriverManager.getConnection(servidor.getJdbcUrl(), "root", servidor.getPassword());
        Statement st = c.createStatement()) {
      st.execute("CREATE DATABASE `" + novo + "` CHARACTER SET utf8mb4");
      st.execute(
          "GRANT ALL PRIVILEGES ON `" + novo + "`.* TO '" + servidor.getUsername() + "'@'%'");
    } catch (SQLException e) {
      throw new IllegalStateException("Não foi possível criar o banco de teste " + novo, e);
    }
    nome = novo;
  }

  /** URL JDBC do banco (não do servidor): mesma forma da do contêiner, com o nome trocado. */
  public String getJdbcUrl() {
    garantir();
    return servidor.getJdbcUrl().replaceFirst("/[^/?]+(\\?|$)", "/" + nome + "$1");
  }

  public String getUsername() {
    garantir();
    return servidor.getUsername();
  }

  public String getPassword() {
    garantir();
    return servidor.getPassword();
  }

  /** Senha do administrador do servidor (só para testes que precisam criar outro banco). */
  public String getRootPassword() {
    garantir();
    return servidor.getPassword();
  }

  public String getNome() {
    garantir();
    return nome;
  }
}
