package com.hortifruti.sl.hortifruti.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;

import com.auth0.jwt.JWT;
import com.auth0.jwt.algorithms.Algorithm;
import com.hortifruti.sl.hortifruti.HortifrutiSlApplication;
import com.hortifruti.sl.hortifruti.config.RequestIdFilter;
import com.hortifruti.sl.hortifruti.integration.sicoob.EgressIpLogger;
import com.hortifruti.sl.hortifruti.model.Role;
import com.hortifruti.sl.hortifruti.model.User;
import com.hortifruti.sl.hortifruti.repository.UserRepository;
import com.hortifruti.sl.hortifruti.support.ProductionLikeEnvironment;
import jakarta.servlet.http.Cookie;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.filter.annotation.TypeExcludeFilters;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;

/**
 * Autenticação PONTA A PONTA, sem simular nada do fluxo: a aplicação inteira sobe com o perfil
 * {@code prod} (cadeia de filtros real, {@code AuthController}, {@code Auth}, {@code
 * LoginProtectionService}, geração/validação de JWT real, blocklist real, refresh tokens
 * persistidos, {@code UserService}) sobre um MySQL 8.4 real com o esquema de produção.
 *
 * <p>O token usado em cada rota protegida é o que o próprio {@code POST /auth} devolveu em cookie.
 * Os únicos objetos preparados "por fora" são as linhas de usuário (inseridas pelo repositório com
 * senha BCrypt real, como o {@code UserService} faria) e, onde o cenário exige um token que o login
 * nunca emitiria (expirado, adulterado), um JWT assinado com o segredo de teste.
 *
 * <p>Nenhuma integração externa é acionada: todas as URLs do perfil são {@code .invalid} e nenhum
 * dos endpoints exercitados aqui chama Focus, Sicoob, BB, R2, Gemini, WhatsApp, Maps, OpenWeather
 * ou Cielo.
 */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(classes = HortifrutiSlApplication.class)
@ActiveProfiles("prod")
@TypeExcludeFilters(ProductionLikeEnvironment.SemClassesDeTeste.class)
class AuthenticationEndToEndMysqlTest {

  private static final String SENHA = "Senha@12345";
  private static final String SEGREDO = "segredo-ficticio-para-teste-de-inicializacao-0123456789";
  private static final String FRONT = "http://localhost:5173";
  private static final Pattern SET_COOKIE_VALUE = Pattern.compile("^([^=]+)=([^;]*)");

  @Container static MySQLContainer mysql = new MySQLContainer("mysql:8.4");

  @MockitoBean EgressIpLogger egressIpLogger;

  @DynamicPropertySource
  static void configurar(DynamicPropertyRegistry registry) throws Exception {
    ProductionLikeEnvironment.registrar(registry, mysql);
  }

  @Autowired WebApplicationContext context;
  @Autowired UserRepository users;
  @Autowired PasswordEncoder encoder;
  @Autowired RequestIdFilter requestIdFilter;

  @Value("${jwt.secret}")
  String jwtSecret;

  MockMvc mvc;

  /** Rate limit real é por IP+rota: cada requisição deste teste usa um IP próprio. */
  private static final AtomicInteger IP = new AtomicInteger(1);

  private static final AtomicInteger SEQ = new AtomicInteger(1);

  @BeforeEach
  void setUp() {
    mvc =
        MockMvcBuilders.webAppContextSetup(context)
            .addFilters(requestIdFilter)
            .apply(springSecurity())
            .build();
  }

  // ------------------------------------------------------------------------------- helpers

  private User criar(String prefixo, Role role, boolean trocarSenha) {
    String username = prefixo + "-" + SEQ.getAndIncrement() + "@teste.local";
    return users.save(
        User.builder()
            .username(username)
            .password(encoder.encode(SENHA))
            .position("Teste")
            .role(role)
            .mustChangePassword(trocarSenha)
            .build());
  }

  private static String novoIp() {
    int n = IP.getAndIncrement();
    return "10.77." + (n / 250) + "." + (n % 250);
  }

  private MockHttpServletRequestBuilder req(MockHttpServletRequestBuilder b) {
    String ip = novoIp();
    return b.with(
        r -> {
          r.setRemoteAddr(ip);
          return r;
        });
  }

  private MockHttpServletResponse login(String username, String senha) throws Exception {
    return mvc.perform(
            req(
                MockMvcRequestBuilders.post("/auth")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"username\":\"" + username + "\",\"password\":\"" + senha + "\"}")))
        .andReturn()
        .getResponse();
  }

  /** Sessão obtida pelo login REAL: valor bruto dos dois cookies emitidos pelo servidor. */
  private record Sessao(String access, String refresh) {}

  private Sessao entrar(User u) throws Exception {
    MockHttpServletResponse r = login(u.getUsername(), SENHA);
    assertThat(r.getStatus()).as("login de %s", u.getUsername()).isEqualTo(200);
    return new Sessao(cookie(r, "auth_token"), cookie(r, "refresh_token"));
  }

  private static String cookie(MockHttpServletResponse r, String nome) {
    for (String header : r.getHeaders(HttpHeaders.SET_COOKIE)) {
      Matcher m = SET_COOKIE_VALUE.matcher(header);
      if (m.find() && m.group(1).equals(nome)) {
        return m.group(2);
      }
    }
    return null;
  }

  private static String setCookie(MockHttpServletResponse r, String nome) {
    return r.getHeaders(HttpHeaders.SET_COOKIE).stream()
        .filter(h -> h.startsWith(nome + "="))
        .findFirst()
        .orElseThrow();
  }

  private MockHttpServletResponse get(String path, Sessao s) throws Exception {
    MockHttpServletRequestBuilder b = MockMvcRequestBuilders.get(path);
    if (s != null) {
      b.cookie(new Cookie("auth_token", s.access()));
    }
    return mvc.perform(req(b)).andReturn().getResponse();
  }

  private MockHttpServletResponse getComToken(String path, String token) throws Exception {
    return mvc.perform(
            req(
                MockMvcRequestBuilders.get(path)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)))
        .andReturn()
        .getResponse();
  }

  private MockHttpServletResponse refresh(String refreshToken) throws Exception {
    return mvc.perform(
            req(
                MockMvcRequestBuilders.post("/auth/refresh")
                    .cookie(new Cookie("refresh_token", refreshToken))))
        .andReturn()
        .getResponse();
  }

  private MockHttpServletResponse trocarSenha(Sessao s, String username, String nova)
      throws Exception {
    return mvc.perform(
            req(
                MockMvcRequestBuilders.put("/users")
                    .cookie(new Cookie("auth_token", s.access()))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"username\":\"" + username + "\",\"password\":\"" + nova + "\"}")))
        .andReturn()
        .getResponse();
  }

  private String jwtAssinado(String subject, Instant expira, String versaoCredencial) {
    var builder =
        JWT.create()
            .withIssuer("auth")
            .withSubject(subject)
            .withClaim("id", 1L)
            .withExpiresAt(expira);
    if (versaoCredencial != null) {
      builder.withClaim("cv", versaoCredencial);
    }
    return builder.sign(Algorithm.HMAC256(jwtSecret));
  }

  // -------------------------------------------------------- 1. login real e identidade

  @Test
  @DisplayName("Login real emite JWT em cookie; o token abre rota protegida com a identidade certa")
  void loginEmiteTokenQueIdentificaOUsuario() throws Exception {
    User gerente = criar("gerente", Role.MANAGER, false);

    MockHttpServletResponse r = login(gerente.getUsername(), SENHA);

    assertThat(r.getStatus()).isEqualTo(200);
    assertThat(r.getContentAsString())
        .contains("\"username\":\"" + gerente.getUsername() + "\"")
        .contains("MANAGER");
    assertThat(r.getContentAsString()).doesNotContain(SENHA).doesNotContain("$2a$");

    // Cookies de produção: HttpOnly, Secure, SameSite=None; o refresh só trafega em /api/auth.
    String acesso = setCookie(r, "auth_token");
    assertThat(acesso).contains("HttpOnly", "Secure", "SameSite=None", "Path=/");
    String renovacao = setCookie(r, "refresh_token");
    assertThat(renovacao).contains("HttpOnly", "Secure", "SameSite=None", "Path=/api/auth");

    Sessao s = new Sessao(cookie(r, "auth_token"), cookie(r, "refresh_token"));
    assertThat(s.access().split("\\.")).as("JWT de 3 partes").hasSize(3);

    MockHttpServletResponse me = get("/auth/me", s);
    assertThat(me.getStatus()).isEqualTo(200);
    assertThat(me.getContentAsString()).contains(gerente.getUsername()).contains("MANAGER");

    assertThat(get("/users/all", s).getStatus())
        .as("rota de gerente com o token real")
        .isEqualTo(200);
  }

  @Test
  @DisplayName("O mesmo token vale por Authorization: Bearer (clientes não-navegador)")
  void tokenPorBearer() throws Exception {
    User gerente = criar("gerente", Role.MANAGER, false);
    Sessao s = entrar(gerente);

    assertThat(getComToken("/users/all", s.access()).getStatus()).isEqualTo(200);
  }

  // ------------------------------------------------------ 2. credenciais e enumeração

  @Test
  @DisplayName("Senha errada e usuário inexistente: mesma resposta 401, sem cookie de sessão")
  void credenciaisInvalidasNaoRevelamNada() throws Exception {
    User u = criar("func", Role.EMPLOYEE, false);

    MockHttpServletResponse senhaErrada = login(u.getUsername(), "senha-errada-1");
    MockHttpServletResponse inexistente =
        login("nao-existe-" + SEQ.get() + "@x.local", "qualquer-1");

    assertThat(senhaErrada.getStatus()).isEqualTo(401);
    assertThat(inexistente.getStatus()).isEqualTo(401);
    assertThat(senhaErrada.getContentAsString()).contains("Credenciais inválidas");
    assertThat(inexistente.getContentAsString()).contains("Credenciais inválidas");
    assertThat(senhaErrada.getHeaders(HttpHeaders.SET_COOKIE)).isEmpty();
    assertThat(inexistente.getHeaders(HttpHeaders.SET_COOKIE)).isEmpty();
    assertThat(senhaErrada.getHeader("X-Request-Id")).isNotBlank();
  }

  // ------------------------------------------------------------- 3. autorização por perfil

  @Test
  @DisplayName("Perfil: funcionário lê clientes mas não alcança rotas de gerente; anônimo é 401")
  void autorizacaoPorPerfil() throws Exception {
    Sessao funcionario = entrar(criar("func", Role.EMPLOYEE, false));
    Sessao gerente = entrar(criar("gerente", Role.MANAGER, false));

    assertThat(get("/users/all", funcionario).getStatus()).isEqualTo(403);
    assertThat(get("/products", funcionario).getStatus()).isEqualTo(403);
    assertThat(get("/users/all", gerente).getStatus()).isEqualTo(200);

    MockHttpServletResponse anonimo = get("/users/all", null);
    assertThat(anonimo.getStatus()).isEqualTo(401);
    assertThat(anonimo.getContentAsString())
        .contains("\"error\":\"Não Autenticado\"")
        .contains("\"requestId\":\"" + anonimo.getHeader("X-Request-Id") + "\"");
  }

  @Test
  @DisplayName("A role vem do banco a cada requisição: rebaixar o usuário vale imediatamente")
  void rebaixamentoDeRoleValeNaProximaRequisicao() throws Exception {
    User u = criar("gerente", Role.MANAGER, false);
    Sessao s = entrar(u);
    assertThat(get("/users/all", s).getStatus()).isEqualTo(200);

    u.setRole(Role.EMPLOYEE);
    users.save(u);

    assertThat(get("/users/all", s).getStatus())
        .as("o claim 'role' do JWT não é fonte de autoridade")
        .isEqualTo(403);
  }

  // ---------------------------------------------------------------- 4. expiração e adulteração

  @Test
  @DisplayName("Token expirado, adulterado, com outro emissor ou 'alg none' -> 401")
  void tokensInvalidos() throws Exception {
    User u = criar("gerente", Role.MANAGER, false);
    String cv = u.getCredentialVersion();

    String expirado = jwtAssinado(u.getUsername(), Instant.now().minusSeconds(5), cv);
    assertThat(getComToken("/users/all", expirado).getStatus()).isEqualTo(401);

    Sessao s = entrar(u);
    String[] partes = s.access().split("\\.");
    String adulterado = partes[0] + "." + partes[1] + "x." + partes[2];
    assertThat(getComToken("/users/all", adulterado).getStatus()).isEqualTo(401);

    String outroEmissor =
        JWT.create()
            .withIssuer("outro")
            .withSubject(u.getUsername())
            .withClaim("cv", cv)
            .withExpiresAt(Instant.now().plusSeconds(600))
            .sign(Algorithm.HMAC256(jwtSecret));
    assertThat(getComToken("/users/all", outroEmissor).getStatus()).isEqualTo(401);

    String semAssinatura =
        java.util.Base64.getUrlEncoder()
                .withoutPadding()
                .encodeToString("{\"alg\":\"none\"}".getBytes())
            + "."
            + partes[1]
            + ".";
    assertThat(getComToken("/users/all", semAssinatura).getStatus()).isEqualTo(401);

    String outroSegredo =
        JWT.create()
            .withIssuer("auth")
            .withSubject(u.getUsername())
            .withClaim("cv", cv)
            .withExpiresAt(Instant.now().plusSeconds(600))
            .sign(Algorithm.HMAC256(SEGREDO + "-diferente"));
    assertThat(getComToken("/users/all", outroSegredo).getStatus()).isEqualTo(401);
  }

  // ------------------------------------------------------------------------- 5. logout

  @Test
  @DisplayName("Logout revoga o access token (blocklist) e o refresh token; cookies são limpos")
  void logoutRevogaAsDuasCredenciais() throws Exception {
    Sessao s = entrar(criar("gerente", Role.MANAGER, false));
    assertThat(get("/users/all", s).getStatus()).isEqualTo(200);

    MockHttpServletResponse out =
        mvc.perform(
                req(
                    MockMvcRequestBuilders.post("/auth/logout")
                        .cookie(new Cookie("auth_token", s.access()))
                        .cookie(new Cookie("refresh_token", s.refresh()))))
            .andReturn()
            .getResponse();

    assertThat(out.getStatus()).isEqualTo(204);
    assertThat(setCookie(out, "auth_token")).contains("Max-Age=0");
    assertThat(setCookie(out, "refresh_token")).contains("Max-Age=0");

    assertThat(get("/users/all", s).getStatus())
        .as("o mesmo JWT, ainda dentro da validade, não vale mais")
        .isEqualTo(401);
    assertThat(refresh(s.refresh()).getStatus()).as("refresh revogado").isEqualTo(401);
  }

  // ------------------------------------------------------------------------- 6. refresh

  @Test
  @DisplayName("Refresh rotaciona o refresh token e emite novo access token válido")
  void refreshRotaciona() throws Exception {
    Sessao s = entrar(criar("gerente", Role.MANAGER, false));

    MockHttpServletResponse r = refresh(s.refresh());

    assertThat(r.getStatus()).isEqualTo(200);
    String novoAcesso = cookie(r, "auth_token");
    String novoRefresh = cookie(r, "refresh_token");
    assertThat(novoRefresh).isNotEqualTo(s.refresh());
    assertThat(getComToken("/users/all", novoAcesso).getStatus()).isEqualTo(200);
    assertThat(refresh(novoRefresh).getStatus())
        .as("o novo refresh também funciona")
        .isEqualTo(200);
  }

  @Test
  @DisplayName("Refresh inexistente/forjado -> 401 com cookies limpos")
  void refreshInvalido() throws Exception {
    MockHttpServletResponse r = refresh("token-que-nunca-foi-emitido");

    assertThat(r.getStatus()).isEqualTo(401);
    assertThat(setCookie(r, "auth_token")).contains("Max-Age=0");
  }

  // --------------------------------------------------------------- 7. alteração de senha

  @Test
  @DisplayName("Trocar a senha derruba as sessões antigas (access e refresh); a nova senha entra")
  void trocaDeSenhaEncerraSessoes() throws Exception {
    User gerente = criar("gerente", Role.MANAGER, false);
    Sessao antiga = entrar(gerente);
    Sessao outraAba = entrar(gerente);
    assertThat(get("/users/all", antiga).getStatus()).isEqualTo(200);

    MockHttpServletResponse troca = trocarSenha(antiga, gerente.getUsername(), "NovaSenha@99");
    assertThat(troca.getStatus()).isEqualTo(200);

    assertThat(get("/users/all", antiga).getStatus()).as("access token anterior").isEqualTo(401);
    assertThat(get("/users/all", outraAba).getStatus()).as("sessão de outra aba").isEqualTo(401);
    assertThat(refresh(antiga.refresh()).getStatus()).as("refresh anterior").isEqualTo(401);
    assertThat(refresh(outraAba.refresh()).getStatus()).as("refresh da outra aba").isEqualTo(401);

    assertThat(login(gerente.getUsername(), SENHA).getStatus()).as("senha antiga").isEqualTo(401);
    MockHttpServletResponse nova = login(gerente.getUsername(), "NovaSenha@99");
    assertThat(nova.getStatus()).as("senha nova").isEqualTo(200);
    assertThat(get("/users/all", new Sessao(cookie(nova, "auth_token"), null)).getStatus())
        .isEqualTo(200);
  }

  @Test
  @DisplayName("Gerente redefine a senha de OUTRO usuário: só as sessões desse usuário caem")
  void redefinicaoPorGerenteAfetaSoOAlvo() throws Exception {
    User gerente = criar("gerente", Role.MANAGER, false);
    User funcionario = criar("func", Role.EMPLOYEE, false);
    Sessao sGerente = entrar(gerente);
    Sessao sFunc = entrar(funcionario);
    assertThat(get("/clients", sFunc).getStatus()).isNotIn(401, 403);

    MockHttpServletResponse r =
        mvc.perform(
                req(
                    MockMvcRequestBuilders.put("/users/" + funcionario.getId())
                        .cookie(new Cookie("auth_token", sGerente.access()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"password\":\"Redefinida@1\"}")))
            .andReturn()
            .getResponse();
    assertThat(r.getStatus()).isEqualTo(200);

    assertThat(get("/clients", sFunc).getStatus()).as("sessão do alvo").isEqualTo(401);
    assertThat(refresh(sFunc.refresh()).getStatus()).isEqualTo(401);
    assertThat(get("/users/all", sGerente).getStatus()).as("sessão do gerente").isEqualTo(200);
  }

  @Test
  @DisplayName(
      "Senha fora do limite é recusada e NÃO derruba a sessão (transação inteira desfeita)")
  void senhaRecusadaNaoDerrubaSessao() throws Exception {
    User gerente = criar("gerente", Role.MANAGER, false);
    Sessao s = entrar(gerente);

    MockHttpServletResponse r = trocarSenha(s, gerente.getUsername(), "curta1");

    assertThat(r.getStatus()).isEqualTo(400);
    assertThat(get("/users/all", s).getStatus()).isEqualTo(200);
    assertThat(refresh(s.refresh()).getStatus()).isEqualTo(200);
    assertThat(login(gerente.getUsername(), SENHA).getStatus()).as("senha mantida").isEqualTo(200);
  }

  // -------------------------------------------------------- 8. usuário removido / sem permissão

  @Test
  @DisplayName("Usuário removido: token e refresh deixam de funcionar")
  void usuarioRemovido() throws Exception {
    User u = criar("func", Role.EMPLOYEE, false);
    Sessao s = entrar(u);
    assertThat(get("/clients", s).getStatus()).isNotIn(401, 403);

    users.deleteById(u.getId());

    assertThat(get("/clients", s).getStatus()).isEqualTo(401);
    assertThat(refresh(s.refresh()).getStatus()).isEqualTo(401);
    assertThat(login(u.getUsername(), SENHA).getStatus()).isEqualTo(401);
  }

  @Test
  @DisplayName("Token válido de usuário renomeado deixa de valer (subject é o username)")
  void usuarioRenomeado() throws Exception {
    User u = criar("func", Role.EMPLOYEE, false);
    Sessao s = entrar(u);

    u.setUsername("renomeado-" + SEQ.getAndIncrement() + "@teste.local");
    users.save(u);

    assertThat(get("/clients", s).getStatus()).isEqualTo(401);
  }

  @Test
  @DisplayName("Token legado (sem a versão da credencial) é recusado; o refresh o substitui")
  void tokenLegadoSemVersao() throws Exception {
    User u = criar("gerente", Role.MANAGER, false);
    Sessao s = entrar(u);
    String legado = jwtAssinado(u.getUsername(), Instant.now().plusSeconds(600), null);

    assertThat(getComToken("/users/all", legado).getStatus()).isEqualTo(401);

    MockHttpServletResponse r = refresh(s.refresh());
    assertThat(r.getStatus()).isEqualTo(200);
    assertThat(getComToken("/users/all", cookie(r, "auth_token")).getStatus()).isEqualTo(200);
  }

  // ------------------------------------------------- 9. troca de senha obrigatória + CORS/CSRF

  @Test
  @DisplayName("Senha temporária: tudo bloqueado (403 padronizado) exceto /auth/me e PUT /users")
  void senhaTemporaria() throws Exception {
    User u = criar("gerente", Role.MANAGER, true);
    Sessao s = entrar(u);

    MockHttpServletResponse bloqueada = get("/users/all", s);
    assertThat(bloqueada.getStatus()).isEqualTo(403);
    assertThat(bloqueada.getContentAsString())
        .contains("\"code\":\"PASSWORD_CHANGE_REQUIRED\"")
        .contains("\"message\":\"Troque sua senha temporária antes de continuar.\"")
        .contains("\"mensagem\":") // alias legado
        .contains("\"requestId\":\"");
    assertThat(get("/auth/me", s).getStatus()).isEqualTo(200);

    assertThat(trocarSenha(s, u.getUsername(), "SenhaDefinitiva@1").getStatus()).isEqualTo(200);
    MockHttpServletResponse novo = login(u.getUsername(), "SenhaDefinitiva@1");
    assertThat(novo.getStatus()).isEqualTo(200);
    assertThat(get("/users/all", new Sessao(cookie(novo, "auth_token"), null)).getStatus())
        .as("flag mustChangePassword limpa pela troca")
        .isEqualTo(200);
  }

  @Test
  @DisplayName("CSRF: escrita com cookie válido e Origin estranha é barrada; Origin do front passa")
  void origemForjadaNaEscrita() throws Exception {
    Sessao gerente = entrar(criar("gerente", Role.MANAGER, false));
    String corpo =
        "{\"username\":\"alvo-"
            + SEQ.getAndIncrement()
            + "@teste.local\",\"password\":\"Senha@12345\",\"position\":\"X\",\"role\":\"EMPLOYEE\"}";

    MockHttpServletResponse forjada =
        mvc.perform(
                req(
                    MockMvcRequestBuilders.post("/users/register")
                        .cookie(new Cookie("auth_token", gerente.access()))
                        .header(HttpHeaders.ORIGIN, "https://site-malicioso.example")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(corpo)))
            .andReturn()
            .getResponse();
    assertThat(forjada.getStatus()).isEqualTo(403);
    // Quem barra é o CorsFilter (1ª camada, texto simples); o check de Origin do SecurityFilter é a
    // 2ª camada e cobre o que escapar dele. Em ambos o efeito é o mesmo: 403 e nada executado.
    assertThat(forjada.getContentAsString()).isNotBlank();
    assertThat(users.findByUsername(corpo.split("\"")[3])).as("nada foi criado").isNull();

    MockHttpServletResponse legitima =
        mvc.perform(
                req(
                    MockMvcRequestBuilders.post("/users/register")
                        .cookie(new Cookie("auth_token", gerente.access()))
                        .header(HttpHeaders.ORIGIN, FRONT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(corpo)))
            .andReturn()
            .getResponse();
    assertThat(legitima.getStatus()).isEqualTo(200);
  }

  @Test
  @DisplayName("CORS: só front/back configurados recebem Allow-Origin com credenciais")
  void cors() throws Exception {
    MockHttpServletResponse permitida =
        mvc.perform(
                req(
                    MockMvcRequestBuilders.options("/auth")
                        .header(HttpHeaders.ORIGIN, FRONT)
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "POST")))
            .andReturn()
            .getResponse();
    assertThat(permitida.getStatus()).isEqualTo(200);
    assertThat(permitida.getHeader(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN)).isEqualTo(FRONT);
    assertThat(permitida.getHeader(HttpHeaders.ACCESS_CONTROL_ALLOW_CREDENTIALS)).isEqualTo("true");

    MockHttpServletResponse negada =
        mvc.perform(
                req(
                    MockMvcRequestBuilders.options("/auth")
                        .header(HttpHeaders.ORIGIN, "https://site-malicioso.example")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "POST")))
            .andReturn()
            .getResponse();
    assertThat(negada.getStatus()).isEqualTo(403);
    assertThat(negada.getHeader(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN)).isNull();
  }

  @Test
  @DisplayName("Várias falhas seguidas bloqueiam o login (lockout real, MySQL), sem vazar o motivo")
  void lockoutPorFalhasRepetidas() throws Exception {
    User u = criar("func", Role.EMPLOYEE, false);
    List<Integer> status = new java.util.ArrayList<>();
    for (int i = 0; i < 8; i++) {
      status.add(login(u.getUsername(), "errada-" + i).getStatus());
    }

    assertThat(status).as("todas as tentativas erradas são 401").containsOnly(401);
    // Com a conta já em lockout, nem a senha correta entra — e a resposta continua genérica.
    MockHttpServletResponse certa = login(u.getUsername(), SENHA);
    assertThat(certa.getStatus()).isEqualTo(401);
    assertThat(certa.getContentAsString()).doesNotContain(SENHA);
  }

  // ------------------------------------- 9. PUT /users só troca a PRÓPRIA senha (PEND-01)

  /** PUT /users com corpo livre; {@code sessao == null} = sem autenticação. */
  private MockHttpServletResponse putUsers(Sessao sessao, String json) throws Exception {
    MockHttpServletRequestBuilder b =
        MockMvcRequestBuilders.put("/users").contentType(MediaType.APPLICATION_JSON).content(json);
    if (sessao != null) {
      b.cookie(new Cookie("auth_token", sessao.access()));
    }
    return mvc.perform(req(b)).andReturn().getResponse();
  }

  @Test
  @DisplayName("PUT /users com o username de OUTRO usuário -> 403; a senha e as sessões dele ficam")
  void trocaPropriaNaoAlteraTerceiros() throws Exception {
    User atacante = criar("atacante", Role.MANAGER, false);
    User vitima = criar("vitima", Role.MANAGER, false);
    Sessao sAtacante = entrar(atacante);
    Sessao sVitima = entrar(vitima);

    MockHttpServletResponse r = trocarSenha(sAtacante, vitima.getUsername(), "SenhaDoAtacante@1");

    assertThat(r.getStatus()).isEqualTo(403);
    assertThat(r.getContentAsString()).doesNotContain("SenhaDoAtacante@1");
    assertThat(login(vitima.getUsername(), SENHA).getStatus()).as("senha da vítima").isEqualTo(200);
    assertThat(login(vitima.getUsername(), "SenhaDoAtacante@1").getStatus()).isEqualTo(401);
    assertThat(get("/users/all", sVitima).getStatus()).as("sessão da vítima").isEqualTo(200);
    assertThat(refresh(sVitima.refresh()).getStatus()).as("refresh da vítima").isEqualTo(200);
    assertThat(get("/users/all", sAtacante).getStatus()).as("sessão do atacante").isEqualTo(200);
    assertThat(login(atacante.getUsername(), SENHA).getStatus())
        .as("senha do atacante")
        .isEqualTo(200);
  }

  @Test
  @DisplayName("Username adulterado (caixa, espaços, sufixo) não identifica outra conta")
  void usernameAdulterado() throws Exception {
    User atacante = criar("atacante", Role.MANAGER, false);
    User vitima = criar("vitima", Role.MANAGER, false);
    Sessao s = entrar(atacante);

    for (String forjado :
        new String[] {
          vitima.getUsername().toUpperCase(),
          " " + vitima.getUsername(),
          vitima.getUsername() + " ",
          atacante.getUsername().toUpperCase()
        }) {
      assertThat(trocarSenha(s, forjado, "SenhaForjada@1").getStatus()).as(forjado).isEqualTo(403);
    }
    assertThat(login(vitima.getUsername(), SENHA).getStatus()).isEqualTo(200);
    assertThat(login(atacante.getUsername(), SENHA).getStatus()).isEqualTo(200);
  }

  @Test
  @DisplayName("PUT /users sem autenticação -> 401; senha nada é alterada")
  void trocaSemAutenticacao() throws Exception {
    User u = criar("gerente", Role.MANAGER, false);

    MockHttpServletResponse r =
        putUsers(null, "{\"username\":\"" + u.getUsername() + "\",\"password\":\"Invasor@123\"}");

    assertThat(r.getStatus()).isEqualTo(401);
    assertThat(login(u.getUsername(), SENHA).getStatus()).isEqualTo(200);
  }

  @Test
  @DisplayName("PUT /users com token adulterado/expirado -> 401")
  void trocaComTokenInvalido() throws Exception {
    User u = criar("gerente", Role.MANAGER, false);
    String expirado = jwtAssinado(u.getUsername(), Instant.now().minusSeconds(60), "x");

    MockHttpServletResponse r =
        mvc.perform(
                req(
                    MockMvcRequestBuilders.put("/users")
                        .cookie(new Cookie("auth_token", expirado))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"password\":\"Invasor@123\"}")))
            .andReturn()
            .getResponse();

    assertThat(r.getStatus()).isEqualTo(401);
    assertThat(login(u.getUsername(), SENHA).getStatus()).isEqualTo(200);
  }

  @Test
  @DisplayName("PUT /users por EMPLOYEE (sem permissão) -> 403, mesmo com o próprio username")
  void trocaPorFuncionario() throws Exception {
    User func = criar("func", Role.EMPLOYEE, false);
    Sessao s = entrar(func);

    MockHttpServletResponse r = trocarSenha(s, func.getUsername(), "NovaSenha@99");

    assertThat(r.getStatus()).isEqualTo(403);
    assertThat(login(func.getUsername(), SENHA).getStatus()).as("senha mantida").isEqualTo(200);
  }

  @Test
  @DisplayName(
      "Sem `username` no corpo (contrato novo): troca a própria senha e derruba as sessões")
  void trocaSemUsernameNoCorpo() throws Exception {
    User gerente = criar("gerente", Role.MANAGER, false);
    Sessao antiga = entrar(gerente);
    Sessao outraAba = entrar(gerente);

    MockHttpServletResponse r = putUsers(antiga, "{\"password\":\"NovaSenha@99\"}");

    assertThat(r.getStatus()).isEqualTo(200);
    assertThat(r.getContentAsString()).contains(gerente.getUsername()).doesNotContain("NovaSenha");
    assertThat(get("/users/all", antiga).getStatus()).isEqualTo(401);
    assertThat(get("/users/all", outraAba).getStatus()).isEqualTo(401);
    assertThat(refresh(outraAba.refresh()).getStatus()).isEqualTo(401);
    assertThat(login(gerente.getUsername(), SENHA).getStatus()).isEqualTo(401);
    assertThat(login(gerente.getUsername(), "NovaSenha@99").getStatus()).isEqualTo(200);
  }

  @Test
  @DisplayName(
      "Conta com senha temporária: a troca (com ou sem username) remove mustChangePassword")
  void trocaRemoveMustChangePassword() throws Exception {
    User admin = criar("admin", Role.MANAGER, true);
    Sessao s = entrar(admin);
    assertThat(get("/clients", s).getStatus()).as("bloqueada antes").isEqualTo(403);
    assertThat(get("/clients", s).getContentAsString()).contains("PASSWORD_CHANGE_REQUIRED");

    // contrato legado do frontend: username + senha
    MockHttpServletResponse troca = trocarSenha(s, admin.getUsername(), "NovaSenha@99");
    assertThat(troca.getStatus()).isEqualTo(200);

    MockHttpServletResponse novo = login(admin.getUsername(), "NovaSenha@99");
    assertThat(novo.getStatus()).isEqualTo(200);
    assertThat(novo.getContentAsString()).contains("\"mustChangePassword\":false");
    Sessao nova = new Sessao(cookie(novo, "auth_token"), cookie(novo, "refresh_token"));
    assertThat(get("/clients", nova).getStatus()).as("liberada depois").isNotIn(401, 403);
    assertThat(get("/clients", s).getStatus()).as("sessão antiga").isEqualTo(401);
  }

  @Test
  @DisplayName("Conta com senha temporária NÃO consegue trocar a senha de outro usuário")
  void contaTemporariaNaoTrocaTerceiros() throws Exception {
    User admin = criar("admin", Role.MANAGER, true);
    User vitima = criar("vitima", Role.MANAGER, false);
    Sessao s = entrar(admin);

    assertThat(trocarSenha(s, vitima.getUsername(), "SenhaForjada@1").getStatus()).isEqualTo(403);

    assertThat(login(vitima.getUsername(), SENHA).getStatus()).isEqualTo(200);
    MockHttpServletResponse ainda = get("/users/all", s);
    assertThat(ainda.getStatus()).as("continua bloqueada").isEqualTo(403);
    assertThat(ainda.getContentAsString()).contains("PASSWORD_CHANGE_REQUIRED");
  }

  @Test
  @DisplayName(
      "A rota administrativa PUT /users/{id} continua redefinindo a senha de outro usuário")
  void rotaAdministrativaPreservada() throws Exception {
    User gerente = criar("gerente", Role.MANAGER, false);
    User func = criar("func", Role.EMPLOYEE, false);
    Sessao sg = entrar(gerente);

    MockHttpServletResponse r =
        mvc.perform(
                req(
                    MockMvcRequestBuilders.put("/users/" + func.getId())
                        .cookie(new Cookie("auth_token", sg.access()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"password\":\"Redefinida@1\"}")))
            .andReturn()
            .getResponse();

    assertThat(r.getStatus()).isEqualTo(200);
    assertThat(login(func.getUsername(), "Redefinida@1").getStatus()).isEqualTo(200);
  }
}
