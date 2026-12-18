package com.hortifruti.sl.hortifruti.service.bootstrap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.IThrowableProxy;
import ch.qos.logback.core.read.ListAppender;
import com.hortifruti.sl.hortifruti.model.Role;
import com.hortifruti.sl.hortifruti.model.User;
import com.hortifruti.sl.hortifruti.repository.UserRepository;
import com.hortifruti.sl.hortifruti.repository.climate.ClimateProductRepository;
import com.hortifruti.sl.hortifruti.repository.freight.FreightConfigRepository;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.slf4j.LoggerFactory;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.env.SystemEnvironmentPropertySource;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

/**
 * Administrador inicial: a senha vem só de {@code BOOTSTRAP_ADMIN_PASSWORD}, nunca é gerada nem
 * impressa. Senhas fictícias; nenhum banco ou serviço externo. Cada cenário captura TUDO que a
 * subida emite (stdout, stderr, todos os níveis de log do logback, mensagens e causas de exceção) e
 * prova que nem a senha nem o seu hash BCrypt aparecem.
 */
class AdminBootstrapPasswordTest {

  private static final String SENHA = "Ficticia#Boot9";

  private UserRepository users;
  private PasswordEncoder encoder;
  private MockEnvironment env;
  private ListAppender<ILoggingEvent> logs;
  private Logger root;
  private Level nivelOriginal;
  private final ByteArrayOutputStream out = new ByteArrayOutputStream();
  private final ByteArrayOutputStream err = new ByteArrayOutputStream();
  private PrintStream outOriginal;
  private PrintStream errOriginal;

  @BeforeEach
  void preparar() {
    users = mock(UserRepository.class);
    encoder = new BCryptPasswordEncoder(4);
    env = new MockEnvironment();
    env.setActiveProfiles("prod");
    when(users.count()).thenReturn(0L);

    root = (Logger) LoggerFactory.getLogger(Logger.ROOT_LOGGER_NAME);
    nivelOriginal = root.getLevel();
    root.setLevel(Level.TRACE);
    logs = new ListAppender<>();
    logs.start();
    root.addAppender(logs);

    outOriginal = System.out;
    errOriginal = System.err;
    System.setOut(new PrintStream(out, true));
    System.setErr(new PrintStream(err, true));
  }

  @AfterEach
  void restaurar() {
    System.setOut(outOriginal);
    System.setErr(errOriginal);
    root.detachAppender(logs);
    root.setLevel(nivelOriginal);
  }

  private InitialDataInitializer runner() {
    ClimateProductRepository produtos = mock(ClimateProductRepository.class);
    FreightConfigRepository frete = mock(FreightConfigRepository.class);
    when(produtos.count()).thenReturn(1L);
    when(produtos.findAll()).thenReturn(List.of());
    when(frete.count()).thenReturn(1L);
    return new InitialDataInitializer(new InitialDataService(users, encoder, produtos, frete, env));
  }

  /** Tudo o que a subida emitiu, em um só texto. */
  private String tudoQueFoiEmitido(Throwable erro) {
    StringBuilder todo = new StringBuilder(out.toString()).append(err.toString());
    for (ILoggingEvent e : logs.list) {
      todo.append(e.getFormattedMessage());
      for (Object a : e.getArgumentArray() == null ? new Object[0] : e.getArgumentArray()) {
        todo.append(a);
      }
      for (IThrowableProxy t = e.getThrowableProxy(); t != null; t = t.getCause()) {
        todo.append(t.getMessage());
      }
      todo.append(e.getMDCPropertyMap());
    }
    for (Throwable t = erro; t != null; t = t.getCause()) {
      todo.append(t.getMessage());
    }
    return todo.toString();
  }

  /**
   * O logback escreve no stdout (com o nível TRACE forçado aqui, até o Spring registra o NOME das
   * chaves lidas — nunca o valor). Prova de que ninguém usa {@code System.out}/{@code System.err}
   * direto: toda linha de stdout é uma linha de log formatada (começa com hora, com ou sem data ISO
   * — o padrão muda conforme o contexto Spring que rodou antes) e stderr é vazio.
   */
  private void semPrintlnSolto() {
    assertThat(out.toString().lines().filter(l -> !l.isBlank()))
        .allMatch(l -> l.matches("^(\\d{4}-\\d{2}-\\d{2}T)?\\d{2}:\\d{2}:\\d{2}\\.\\d+.*"));
    assertThat(err.toString()).as("nada em stderr").isEmpty();
  }

  private static User capturar(UserRepository users) {
    ArgumentCaptor<User> c = ArgumentCaptor.forClass(User.class);
    verify(users, times(1)).save(c.capture());
    return c.getValue();
  }

  @Test
  @DisplayName(
      "Sem administrador e com a variável: cria 'admin' MANAGER, troca obrigatória, BCrypt")
  void criaComASenhaDaVariavel() throws Exception {
    env.setProperty("bootstrap.admin.password", SENHA);

    runner().run();

    User admin = capturar(users);
    assertThat(admin.getUsername()).isEqualTo("admin");
    assertThat(admin.getRole()).isEqualTo(Role.MANAGER);
    assertThat(admin.isMustChangePassword()).isTrue();
    assertThat(admin.getPassword()).startsWith("$2").isNotEqualTo(SENHA);
    assertThat(encoder.matches(SENHA, admin.getPassword()))
        .as("hash do mecanismo do projeto")
        .isTrue();
  }

  @Test
  @DisplayName(
      "A variável de ambiente BOOTSTRAP_ADMIN_PASSWORD chega à propriedade lida pelo código")
  void variavelDeAmbienteEhMapeada() throws Exception {
    StandardEnvironment real = new StandardEnvironment();
    real.getPropertySources()
        .addFirst(
            new SystemEnvironmentPropertySource(
                "systemEnvironment-teste", Map.of("BOOTSTRAP_ADMIN_PASSWORD", SENHA)));
    real.setActiveProfiles("prod");
    ClimateProductRepository produtos = mock(ClimateProductRepository.class);
    FreightConfigRepository frete = mock(FreightConfigRepository.class);
    when(produtos.count()).thenReturn(1L);
    when(produtos.findAll()).thenReturn(List.of());
    when(frete.count()).thenReturn(1L);

    new InitialDataInitializer(new InitialDataService(users, encoder, produtos, frete, real)).run();

    assertThat(encoder.matches(SENHA, capturar(users).getPassword())).isTrue();
  }

  @Test
  @DisplayName("Chave literal BOOTSTRAP_ADMIN_PASSWORD (ex.: fonte .env) também é aceita")
  void chaveLiteral() throws Exception {
    env.setProperty("BOOTSTRAP_ADMIN_PASSWORD", SENHA);

    runner().run();

    assertThat(encoder.matches(SENHA, capturar(users).getPassword())).isTrue();
  }

  @Test
  @DisplayName("Com usuários já cadastrados e SEM a variável: sobe normalmente, nada é gravado")
  void existenteSemVariavelSobeNormal() throws Exception {
    when(users.count()).thenReturn(1L);

    runner().run();

    verify(users, never()).save(any());
    assertThat(tudoQueFoiEmitido(null)).doesNotContain("BOOTSTRAP_ADMIN_PASSWORD");
  }

  @Test
  @DisplayName("Com usuários já cadastrados e COM a variável: a senha existente não é tocada")
  void existenteComVariavelNaoAltera() throws Exception {
    when(users.count()).thenReturn(1L);
    env.setProperty("bootstrap.admin.password", SENHA);

    runner().run();

    verify(users, never()).save(any());
    verify(users, never()).deleteAll();
  }

  @Test
  @DisplayName("Sem usuários e sem a variável: falha segura, nomeando a variável, sem criar conta")
  void semUsuariosSemVariavelFalha() {
    for (String valor : new String[] {null, "", "   "}) {
      MockEnvironment e = new MockEnvironment();
      e.setActiveProfiles("prod");
      if (valor != null) {
        e.setProperty("bootstrap.admin.password", valor);
      }
      env = e;

      assertThatThrownBy(() -> runner().run())
          .isInstanceOf(IllegalStateException.class)
          .hasMessageContaining("BOOTSTRAP_ADMIN_PASSWORD");
    }
    verify(users, never()).save(any());
  }

  @Test
  @DisplayName("Senha fora da regra (8–20): falha sem expor o valor, sem criar conta")
  void senhaInvalidaFalhaSemExporAcredencial() {
    for (String ruim : new String[] {"Curta#1", "Esta#Senha#Tem#Mais#De#Vinte#Caracteres"}) {
      env.setProperty("bootstrap.admin.password", ruim);
      Throwable[] erro = new Throwable[1];

      assertThatThrownBy(() -> runner().run())
          .isInstanceOf(IllegalStateException.class)
          .hasMessageContaining("BOOTSTRAP_ADMIN_PASSWORD")
          .hasMessageContaining("entre 8 e 20")
          .satisfies(t -> erro[0] = t);

      assertThat(tudoQueFoiEmitido(erro[0])).doesNotContain(ruim);
      assertThat(erro[0].getCause()).as("sem causa que carregue o valor").isNull();
    }
    verify(users, never()).save(any());
  }

  @Test
  @DisplayName("Reinicialização: segunda subida não recria nem altera o administrador")
  void reinicializacaoNaoAltera() throws Exception {
    env.setProperty("bootstrap.admin.password", SENHA);
    runner().run();
    User criado = capturar(users);
    String hashOriginal = criado.getPassword();

    when(users.count()).thenReturn(1L);
    env.setProperty("bootstrap.admin.password", "Outra#Senha77");
    runner().run();

    verify(users, times(1)).save(any());
    assertThat(criado.getPassword()).isEqualTo(hashOriginal);
    assertThat(encoder.matches(SENHA, criado.getPassword())).isTrue();
  }

  @Test
  @DisplayName("Logs, stdout, stderr e exceções NUNCA contêm a senha nem o hash (todos os níveis)")
  void nadaVazaNaSubida() throws Exception {
    env.setProperty("bootstrap.admin.password", SENHA);

    runner().run();

    String hash = capturar(users).getPassword();
    String emitido = tudoQueFoiEmitido(null);
    assertThat(logs.list)
        .as("a criação foi registrada")
        .anyMatch(e -> e.getFormattedMessage().contains("criada"));
    assertThat(emitido)
        .contains("admin")
        .doesNotContain(SENHA)
        .doesNotContain(hash)
        .doesNotContain("$2a$")
        .doesNotContain("$2b$")
        .doesNotContainIgnoringCase("senha temporária");
    semPrintlnSolto();
    assertThat(err.toString()).as("nada em stderr").isEmpty();
  }

  @Test
  @DisplayName("Falhas (variável ausente / inválida) também não vazam nada")
  void falhasNaoVazam() {
    env.setProperty("bootstrap.admin.password", "Curta#1");
    Throwable[] erro = new Throwable[1];
    assertThatThrownBy(() -> runner().run()).satisfies(t -> erro[0] = t);

    String emitido = tudoQueFoiEmitido(erro[0]);
    assertThat(emitido).doesNotContain("Curta#1");
    semPrintlnSolto();
  }
}
