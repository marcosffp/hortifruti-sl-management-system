package com.hortifruti.sl.hortifruti.config.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;

import com.auth0.jwt.JWT;
import com.auth0.jwt.algorithms.Algorithm;
import com.hortifruti.sl.hortifruti.config.RequestIdFilter;
import com.hortifruti.sl.hortifruti.controller.invoice.InvoiceController;
import com.hortifruti.sl.hortifruti.controller.operation.ExternalOperationController;
import com.hortifruti.sl.hortifruti.controller.purchase.ClientController;
import com.hortifruti.sl.hortifruti.controller.purchase.NotaController;
import com.hortifruti.sl.hortifruti.controller.user.UserController;
import com.hortifruti.sl.hortifruti.exception.GlobalExceptionHandler;
import com.hortifruti.sl.hortifruti.exception.auth.TokenException;
import com.hortifruti.sl.hortifruti.model.Role;
import com.hortifruti.sl.hortifruti.model.User;
import com.hortifruti.sl.hortifruti.repository.UserRepository;
import com.hortifruti.sl.hortifruti.service.invoice.InvoiceService;
import com.hortifruti.sl.hortifruti.service.invoice.IssueInvoiceWithBilletService;
import com.hortifruti.sl.hortifruti.service.invoice.annulment.InvoiceAnnulmentService;
import com.hortifruti.sl.hortifruti.service.operation.ExternalOperationAdminService;
import com.hortifruti.sl.hortifruti.service.purchase.client.ClientService;
import com.hortifruti.sl.hortifruti.service.purchase.nota.CapturaNotaPendenteService;
import com.hortifruti.sl.hortifruti.service.purchase.nota.GeminiExtractionService;
import com.hortifruti.sl.hortifruti.service.purchase.nota.NotaUploadService;
import com.hortifruti.sl.hortifruti.service.purchase.tabelapreco.NotaPrecoOficialChecker;
import com.hortifruti.sl.hortifruti.service.user.UserService;
import jakarta.servlet.http.Cookie;
import java.time.Instant;
import java.util.Date;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.springframework.test.context.web.WebAppConfiguration;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

/**
 * Segurança ponta a ponta com a {@code SecurityFilterChain} <b>REAL</b> (Etapa 3.8.7).
 *
 * <p><b>O que é real:</b> {@link SecurityConfig} (matchers, CORS, sessão stateless,
 * {@code @EnableMethodSecurity}), {@link SecurityFilter} (JWT por cookie/Bearer, bloqueio de troca
 * de senha, checagem de Origin), {@link DeviceTokenAuthFilter}, {@link RateLimitingFilter}, {@link
 * TokenConfiguration} + {@link TokenBlocklist} (tokens HS256 de verdade, assinados com um segredo
 * de teste), {@link RequestIdFilter}, {@link GlobalExceptionHandler}, o firewall do Spring Security
 * e os controllers.
 *
 * <p><b>O que é simulado (só fronteiras externas ao comportamento testado):</b> o acesso a dados
 * ({@link UserRepository}, serviços dos controllers) e {@link DeviceTokenValidator}, cuja
 * implementação consulta o banco. Os filtros NÃO são substituídos. Nenhuma credencial real.
 *
 * <p><b>Limite:</b> não passa pelo contêiner servlet real (Tomcat) nem pelo banco; os controllers
 * usados são os mínimos para cobrir cada tipo de regra (matcher por rota, {@code @PreAuthorize},
 * catch-all, rota de dispositivo). A matriz completa por rota continua em {@code
 * AuthorizationMatrixCharacterizationTest}, que segue como teste complementar.
 */
@ExtendWith(SpringExtension.class)
@WebAppConfiguration
@ContextConfiguration(classes = SecurityFilterChainRealTest.Config.class)
@TestPropertySource(
    properties = {
      "frontend.url=http://localhost:3000",
      "backend.url=http://localhost:8080",
      "jwt.secret=segredo-de-teste-da-cadeia-real-0123456789abcdef",
      "jwt.expiration-minutes=60",
      "r2.environment=test"
    })
class SecurityFilterChainRealTest {

  private static final String SEGREDO = "segredo-de-teste-da-cadeia-real-0123456789abcdef";

  static final UserRepository USERS = mock(UserRepository.class);
  static final DeviceTokenValidator DEVICES = mock(DeviceTokenValidator.class);

  @Configuration
  @EnableWebMvc
  @Import({
    SecurityConfig.class,
    SecurityFilter.class,
    RateLimitingFilter.class,
    DeviceTokenAuthFilter.class,
    TokenConfiguration.class,
    TokenBlocklist.class,
    RequestIdFilter.class,
    GlobalExceptionHandler.class
  })
  static class Config {
    @Bean
    UserRepository userRepository() {
      return USERS;
    }

    @Bean
    DeviceTokenValidator deviceTokenValidator() {
      return DEVICES;
    }

    @Bean
    ClientController clientController() {
      return new ClientController(mock(ClientService.class));
    }

    @Bean
    UserController userController() {
      return new UserController(mock(UserService.class));
    }

    @Bean
    ExternalOperationController externalOperationController() {
      return new ExternalOperationController(mock(ExternalOperationAdminService.class));
    }

    @Bean
    InvoiceController invoiceController() {
      return new InvoiceController(
          mock(InvoiceService.class),
          mock(IssueInvoiceWithBilletService.class),
          mock(InvoiceAnnulmentService.class));
    }

    @Bean
    NotaController notaController() {
      return new NotaController(
          mock(NotaUploadService.class),
          mock(GeminiExtractionService.class),
          mock(CapturaNotaPendenteService.class),
          mock(NotaPrecoOficialChecker.class));
    }
  }

  @Autowired WebApplicationContext context;
  @Autowired TokenConfiguration tokens;
  @Autowired TokenBlocklist blocklist;
  @Autowired RequestIdFilter requestIdFilter;

  MockMvc mvc;

  /** Cada requisição usa um IP diferente: o rate limit real é por IP+rota e não deve interferir. */
  private static final AtomicInteger IP = new AtomicInteger(1);

  private static String novoIp() {
    int n = IP.getAndIncrement();
    return "10.9." + (n / 250) + "." + (n % 250);
  }

  @BeforeEach
  void setUp() {
    reset(USERS, DEVICES);
    mvc =
        MockMvcBuilders.webAppContextSetup(context)
            .addFilters(requestIdFilter)
            .apply(springSecurity())
            .build();
  }

  // ------------------------------------------------------------------------------- helpers

  private User usuario(long id, String username, Role role, boolean trocarSenha) {
    User u =
        User.builder().id(id).username(username).role(role).mustChangePassword(trocarSenha).build();
    when(USERS.findByUsername(username)).thenReturn(u);
    when(USERS.findById(id)).thenReturn(Optional.of(u));
    return u;
  }

  private String jwt(long id, String username, Role role) {
    // Mesma credencial (sem senha) do usuário que usuario() devolve: a versão da credencial bate.
    return tokens.generateToken(User.builder().id(id).username(username).role(role).build());
  }

  private MockHttpServletRequestBuilder req(HttpMethod method, String path) {
    return MockMvcRequestBuilders.request(method, path)
        .with(
            r -> {
              r.setRemoteAddr(novoIp());
              return r;
            });
  }

  private MockHttpServletRequestBuilder comBearer(HttpMethod m, String path, String token) {
    return req(m, path).header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
  }

  private MockHttpServletRequestBuilder comCookie(HttpMethod m, String path, String token) {
    return req(m, path).cookie(new Cookie("auth_token", token));
  }

  private MockHttpServletResponse executa(MockHttpServletRequestBuilder b) throws Exception {
    return mvc.perform(b).andReturn().getResponse();
  }

  private static boolean negado(int status) {
    return status == 401 || status == 403;
  }

  // ------------------------------------------------------------- 1. público x protegido

  @Test
  @DisplayName("Rotas públicas não são barradas para anônimos")
  void rotasPublicas() throws Exception {
    // Não há controller para estas rotas no contexto (404): o que importa é não ser 401/403.
    for (String path :
        new String[] {
          "/auth", "/auth/refresh", "/auth/logout", "/actuator/health", "/backup/oauth2callback"
        }) {
      assertThat(negado(executa(req(HttpMethod.POST, path)).getStatus()))
          .as("anônimo em POST %s", path)
          .isFalse();
    }
  }

  @Test
  @DisplayName(
      "Token inválido anexado: /auth, /auth/refresh e /auth/logout o ignoram; as demais rotas públicas o validam (401)")
  void tokenInvalidoEmRotaPublica() throws Exception {
    for (String path : new String[] {"/auth", "/auth/refresh", "/auth/logout"}) {
      assertThat(negado(executa(comBearer(HttpMethod.POST, path, "lixo")).getStatus()))
          .as("POST %s com token inválido", path)
          .isFalse();
    }
    // Comportamento real (caracterizado): fora dessas três, o SecurityFilter valida qualquer token
    // presente ANTES de a regra permitAll ser avaliada. Healthcheck e callback OAuth não enviam
    // o cookie, então não são afetados hoje; um cookie vencido anexado a eles daria 401.
    for (String path : new String[] {"/actuator/health", "/backup/oauth2callback", "/auth/me"}) {
      assertThat(executa(comBearer(HttpMethod.GET, path, "lixo")).getStatus())
          .as("GET %s com token inválido", path)
          .isEqualTo(401);
    }
  }

  @Test
  @DisplayName(
      "Rota protegida sem token -> 401 (Etapa 4: anônimo é 'não autenticado', não 'sem permissão')")
  void protegidaSemToken() throws Exception {
    MockHttpServletResponse r = executa(req(HttpMethod.GET, "/clients"));
    assertThat(r.getStatus()).isEqualTo(401);
    verifyNoInteractions(USERS);
  }

  @Test
  @DisplayName("Erros da cadeia: corpo padrão {error,message,timestamp,requestId} + alias legado")
  void corpoDeErroPadronizadoNaCadeia() throws Exception {
    MockHttpServletResponse anonimo = executa(req(HttpMethod.GET, "/clients"));
    assertThat(anonimo.getContentType()).startsWith("application/json");
    String corpo = anonimo.getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
    assertThat(corpo)
        .contains("\"error\":\"Não Autenticado\"")
        .contains("\"message\":\"Autenticação necessária. Faça login para continuar.\"")
        .contains("\"timestamp\":\"")
        .contains("\"requestId\":\"" + anonimo.getHeader("X-Request-Id") + "\"")
        // alias legado, mesmo valor: nenhum consumidor externo quebra em silêncio
        .contains("\"erro\":\"Autenticação necessária. Faça login para continuar.\"");

    usuario(1, "e@x.com", Role.EMPLOYEE, false);
    MockHttpServletResponse semPermissao =
        executa(comBearer(HttpMethod.GET, "/users/all", jwt(1, "e@x.com", Role.EMPLOYEE)));
    assertThat(semPermissao.getStatus()).isEqualTo(403);
    assertThat(semPermissao.getContentType()).startsWith("application/json");
    assertThat(semPermissao.getContentAsString(java.nio.charset.StandardCharsets.UTF_8))
        .contains("\"error\":\"Acesso Negado\"")
        .contains("\"requestId\":\"");
  }

  // --------------------------------------------------------------------- 2. tokens inválidos

  @Test
  @DisplayName("Token inválido -> 401 (e não 403): é o sinal para o front tentar /auth/refresh")
  void tokenInvalido() throws Exception {
    MockHttpServletResponse r = executa(comBearer(HttpMethod.GET, "/clients", "isto.nao.e.jwt"));
    assertThat(r.getStatus()).isEqualTo(401);
    assertThat(r.getContentAsString()).contains("Sessão expirada ou token inválido");
    // não vaza detalhe do parser JWT
    assertThat(r.getContentAsString()).doesNotContain("JWT").doesNotContain("Exception");
  }

  @Test
  @DisplayName("Token assinado com outro segredo -> 401")
  void tokenComOutroSegredo() throws Exception {
    usuario(1, "e@x.com", Role.EMPLOYEE, false);
    String forjado =
        JWT.create()
            .withIssuer("auth")
            .withSubject("e@x.com")
            .withExpiresAt(Instant.now().plusSeconds(600))
            .sign(Algorithm.HMAC256("outro-segredo-qualquer-0123456789abcdef"));

    assertThat(executa(comBearer(HttpMethod.GET, "/clients", forjado)).getStatus()).isEqualTo(401);
  }

  @Test
  @DisplayName("Token expirado -> 401")
  void tokenExpirado() throws Exception {
    usuario(1, "e@x.com", Role.EMPLOYEE, false);
    String expirado =
        JWT.create()
            .withIssuer("auth")
            .withSubject("e@x.com")
            .withExpiresAt(Date.from(Instant.now().minusSeconds(60)))
            .sign(Algorithm.HMAC256(SEGREDO));

    assertThat(executa(comBearer(HttpMethod.GET, "/clients", expirado)).getStatus()).isEqualTo(401);
  }

  @Test
  @DisplayName("Token de emissor diferente -> 401")
  void emissorDiferente() throws Exception {
    usuario(1, "e@x.com", Role.EMPLOYEE, false);
    String outroEmissor =
        JWT.create()
            .withIssuer("outro")
            .withSubject("e@x.com")
            .withExpiresAt(Instant.now().plusSeconds(600))
            .sign(Algorithm.HMAC256(SEGREDO));

    assertThat(executa(comBearer(HttpMethod.GET, "/clients", outroEmissor)).getStatus())
        .isEqualTo(401);
  }

  @Test
  @DisplayName("Token revogado no logout (blocklist) -> 401 mesmo dentro da validade")
  void tokenRevogado() throws Exception {
    usuario(77, "revogado@x.com", Role.EMPLOYEE, false);
    String token = jwt(77, "revogado@x.com", Role.EMPLOYEE);
    assertThat(executa(comBearer(HttpMethod.GET, "/clients", token)).getStatus()).isEqualTo(200);

    tokens.revokeToken(token);

    assertThat(executa(comBearer(HttpMethod.GET, "/clients", token)).getStatus()).isEqualTo(401);
    assertThat(blocklist.isRevoked(token)).isTrue();
  }

  @Test
  @DisplayName("Token válido de usuário que não existe mais -> segue anônimo -> 401")
  void usuarioInexistente() throws Exception {
    when(USERS.findByUsername("fantasma@x.com")).thenReturn(null);
    String token = jwt(9, "fantasma@x.com", Role.MANAGER);

    assertThat(executa(comBearer(HttpMethod.GET, "/clients", token)).getStatus()).isEqualTo(401);
  }

  @Test
  @DisplayName("Senha trocada depois da emissão -> access token antigo é recusado (401)")
  void tokenAnteriorATrocaDeSenha() throws Exception {
    User antes =
        User.builder().id(5L).username("g@x.com").role(Role.MANAGER).password("hash-1").build();
    String token = tokens.generateToken(antes);

    when(USERS.findByUsername("g@x.com")).thenReturn(antes);
    assertThat(executa(comBearer(HttpMethod.GET, "/clients", token)).getStatus())
        .as("com a senha original o token vale")
        .isNotIn(401, 403);

    User depois =
        User.builder().id(5L).username("g@x.com").role(Role.MANAGER).password("hash-2").build();
    when(USERS.findByUsername("g@x.com")).thenReturn(depois);
    MockHttpServletResponse r = executa(comBearer(HttpMethod.GET, "/clients", token));
    assertThat(r.getStatus()).as("após a troca de senha o mesmo token cai").isEqualTo(401);
  }

  @Test
  @DisplayName("Token sem a versão da credencial (emitido antes do controle) -> 401 uma única vez")
  void tokenLegadoSemVersaoDaCredencial() throws Exception {
    usuario(6, "h@x.com", Role.MANAGER, false);
    String legado =
        com.auth0
            .jwt
            .JWT
            .create()
            .withIssuer("auth")
            .withSubject("h@x.com")
            .withClaim("id", 6L)
            .withExpiresAt(java.time.Instant.now().plusSeconds(600))
            .sign(com.auth0.jwt.algorithms.Algorithm.HMAC256(SEGREDO));

    assertThat(executa(comBearer(HttpMethod.GET, "/clients", legado)).getStatus()).isEqualTo(401);
  }

  @Test
  @DisplayName(
      "Falha do banco ao validar a sessão -> 503 (não 401/403: não deve deslogar o usuário)")
  void bancoIndisponivel() throws Exception {
    String token = jwt(1, "e@x.com", Role.EMPLOYEE);
    when(USERS.findByUsername("e@x.com")).thenThrow(new IllegalStateException("db down"));

    MockHttpServletResponse r = executa(comBearer(HttpMethod.GET, "/clients", token));

    assertThat(r.getStatus()).isEqualTo(503);
    assertThat(r.getContentAsString()).doesNotContain("db down");
  }

  // ------------------------------------------------------------- 3. token válido por perfil

  @Test
  @DisplayName("Token válido (Bearer e cookie) autentica; EMPLOYEE lê clientes")
  void tokenValido() throws Exception {
    usuario(1, "e@x.com", Role.EMPLOYEE, false);
    String token = jwt(1, "e@x.com", Role.EMPLOYEE);

    assertThat(executa(comBearer(HttpMethod.GET, "/clients", token)).getStatus()).isEqualTo(200);
    assertThat(executa(comCookie(HttpMethod.GET, "/clients", token)).getStatus()).isEqualTo(200);
  }

  @Test
  @DisplayName(
      "401 x 403: sem permissão (EMPLOYEE em rota de MANAGER) é 403 e o corpo é JSON padrão")
  void semPermissaoE403() throws Exception {
    usuario(1, "e@x.com", Role.EMPLOYEE, false);
    String token = jwt(1, "e@x.com", Role.EMPLOYEE);

    // regra por rota no SecurityConfig
    assertThat(executa(comBearer(HttpMethod.GET, "/users/all", token)).getStatus()).isEqualTo(403);
    assertThat(executa(comBearer(HttpMethod.GET, "/external-operations", token)).getStatus())
        .isEqualTo(403);

    // @PreAuthorize no controller (passa pelo catch-all e é negado dentro do método)
    MockHttpServletResponse r = executa(comBearer(HttpMethod.DELETE, "/clients/1", token));
    assertThat(r.getStatus()).isEqualTo(403);
    assertThat(r.getContentAsString())
        .contains("Acesso Negado")
        .contains("Você não tem permissão para acessar este recurso.");
  }

  @Test
  @DisplayName("MANAGER passa nas regras de MANAGER (rota e @PreAuthorize)")
  void managerPermitido() throws Exception {
    usuario(2, "m@x.com", Role.MANAGER, false);
    String token = jwt(2, "m@x.com", Role.MANAGER);

    assertThat(executa(comBearer(HttpMethod.GET, "/users/all", token)).getStatus()).isEqualTo(200);
    assertThat(
            executa(comBearer(HttpMethod.GET, "/external-operations/summary", token)).getStatus())
        .isEqualTo(200);
    assertThat(executa(comBearer(HttpMethod.DELETE, "/clients/1", token)).getStatus())
        .isEqualTo(204);
  }

  @Test
  @DisplayName("Rota sem regra própria (catch-all) exige EMPLOYEE ou MANAGER")
  void catchAll() throws Exception {
    usuario(1, "e@x.com", Role.EMPLOYEE, false);
    String token = jwt(1, "e@x.com", Role.EMPLOYEE);

    assertThat(negado(executa(req(HttpMethod.GET, "/invoices/open")).getStatus())).isTrue();
    assertThat(negado(executa(comBearer(HttpMethod.GET, "/invoices/open", token)).getStatus()))
        .isFalse();
    assertThat(
            negado(executa(comBearer(HttpMethod.GET, "/rota/que/nao/existe", token)).getStatus()))
        .isFalse();
    assertThat(negado(executa(req(HttpMethod.GET, "/rota/que/nao/existe")).getStatus())).isTrue();
  }

  // ----------------------------------------------------------- 4. troca de senha obrigatória

  @Test
  @DisplayName(
      "mustChangePassword: tudo bloqueado (403 PASSWORD_CHANGE_REQUIRED), salvo /auth/me e PUT /users")
  void trocaDeSenhaObrigatoria() throws Exception {
    usuario(3, "t@x.com", Role.MANAGER, true);
    String token = jwt(3, "t@x.com", Role.MANAGER);

    MockHttpServletResponse bloqueada = executa(comBearer(HttpMethod.GET, "/clients", token));
    assertThat(bloqueada.getStatus()).isEqualTo(403);
    assertThat(bloqueada.getContentAsString()).contains("PASSWORD_CHANGE_REQUIRED");
    assertThat(executa(comBearer(HttpMethod.GET, "/users/all", token)).getStatus()).isEqualTo(403);

    // /auth/me é liberado pelo filtro (não há controller aqui: 404, não 403)
    assertThat(executa(comBearer(HttpMethod.GET, "/auth/me", token)).getStatus()).isEqualTo(404);
    // PUT /users (a troca de senha) passa do filtro; o corpo inválido vira 400 do controller
    assertThat(
            executa(
                    comBearer(HttpMethod.PUT, "/users", token)
                        .contentType("application/json")
                        .content("{}"))
                .getStatus())
        .isEqualTo(400);
  }

  // ------------------------------------------------------------------- 5. CSRF por Origin

  @Test
  @DisplayName("Origin forjada em método de escrita -> 403 mesmo com token de MANAGER válido")
  void origemForjada() throws Exception {
    usuario(2, "m@x.com", Role.MANAGER, false);
    String token = jwt(2, "m@x.com", Role.MANAGER);

    MockHttpServletResponse r =
        executa(
            comCookie(HttpMethod.DELETE, "/clients/1", token)
                .header("Origin", "https://evil.example"));
    assertThat(r.getStatus()).isEqualTo(403);
    // Quem barra primeiro é o CorsFilter do Spring (origem fora de frontend.url/backend.url);
    // a checagem do SecurityFilter é a segunda linha de defesa para o que passar por ele.
    assertThat(r.getContentAsString()).isNotEmpty();

    // Origin do front e ausência de Origin (cliente não-browser) passam
    assertThat(
            executa(
                    comCookie(HttpMethod.DELETE, "/clients/1", token)
                        .header("Origin", "http://localhost:3000"))
                .getStatus())
        .isEqualTo(204);
    assertThat(executa(comCookie(HttpMethod.DELETE, "/clients/1", token)).getStatus())
        .isEqualTo(204);
    // O CorsFilter também recusa GET com Origin não permitida (cross-origin de outro site)
    usuario(1, "e@x.com", Role.EMPLOYEE, false);
    assertThat(
            executa(
                    comCookie(HttpMethod.GET, "/clients", jwt(1, "e@x.com", Role.EMPLOYEE))
                        .header("Origin", "https://evil.example"))
                .getStatus())
        .isEqualTo(403);
  }

  // ---------------------------------------------------------------- 6. filtro de dispositivo

  private MockHttpServletRequestBuilder comDispositivo(HttpMethod m, String path) {
    return req(m, path).cookie(new Cookie("device_token", "token-opaco-de-teste"));
  }

  @Test
  @DisplayName("Dispositivo vinculado: só o endpoint de captura; tudo o mais é 403")
  void dispositivoSoCaptura() throws Exception {
    usuario(2, "m@x.com", Role.MANAGER, false);
    when(DEVICES.validarToken("token-opaco-de-teste"))
        .thenReturn(new DeviceTokenValidator.DispositivoAutenticado(2L, 55L));

    // captura: a cadeia deixa passar (o resultado do controller simulado não importa aqui)
    MockHttpServletResponse captura =
        mvc.perform(
                MockMvcRequestBuilders.multipart("/api/compras/notas/capturas")
                    .file(new MockMultipartFile("file", "n.jpg", "image/jpeg", new byte[] {1}))
                    .cookie(new Cookie("device_token", "token-opaco-de-teste"))
                    .with(
                        r -> {
                          r.setRemoteAddr(novoIp());
                          return r;
                        }))
            .andReturn()
            .getResponse();
    assertThat(negado(captura.getStatus())).isFalse();

    // o dispositivo NÃO herda o acesso de MANAGER do dono
    for (String path :
        new String[] {
          "/clients", "/users/all", "/invoices/open", "/api/compras/notas/pendentes", "/qualquer"
        }) {
      assertThat(executa(comDispositivo(HttpMethod.GET, path)).getStatus())
          .as("dispositivo em GET %s", path)
          .isEqualTo(403);
    }
  }

  @Test
  @DisplayName("Dispositivo revogado/inválido -> 401; dono removido -> 401")
  void dispositivoInvalido() throws Exception {
    when(DEVICES.validarToken("token-opaco-de-teste")).thenThrow(new TokenException("revogado"));
    MockHttpServletResponse r = executa(comDispositivo(HttpMethod.GET, "/clients"));
    assertThat(r.getStatus()).isEqualTo(401);
    assertThat(r.getContentAsString()).doesNotContain("revogado");

    reset(DEVICES);
    when(DEVICES.validarToken("token-opaco-de-teste"))
        .thenReturn(new DeviceTokenValidator.DispositivoAutenticado(404L, 55L));
    when(USERS.findById(anyLong())).thenReturn(Optional.empty());
    assertThat(executa(comDispositivo(HttpMethod.GET, "/clients")).getStatus()).isEqualTo(401);
  }

  @Test
  @DisplayName(
      "Cookie de dispositivo não substitui o JWT: sem JWT, rotas de usuário seguem negadas")
  void dispositivoNaoViraSessao() throws Exception {
    usuario(2, "m@x.com", Role.MANAGER, false);
    when(DEVICES.validarToken("token-opaco-de-teste"))
        .thenReturn(new DeviceTokenValidator.DispositivoAutenticado(2L, 55L));

    assertThat(executa(comDispositivo(HttpMethod.GET, "/users/all")).getStatus()).isEqualTo(403);
    assertThat(executa(comDispositivo(HttpMethod.DELETE, "/clients/1")).getStatus()).isEqualTo(403);
  }

  // --------------------------------------------------------------------- 7. sem bypass

  @ParameterizedTest(name = "caminho alternativo {0} nunca dá acesso")
  @ValueSource(
      strings = {
        "/users/all/",
        "//users/all",
        "/users//all",
        "/users/./all",
        "/users/all;jsessionid=1",
        "/users/all%2F",
        "/users/all%00",
        "/users/%2e%2e/users/all",
        "/USERS/all",
        "/users/all.json",
        "/users/all/..;/all",
        "/clients/1/../../users/all"
      })
  void semBypassPorCaminhosAlternativos(String path) throws Exception {
    usuario(1, "e@x.com", Role.EMPLOYEE, false);
    String employee = jwt(1, "e@x.com", Role.EMPLOYEE);

    // anônimo e EMPLOYEE: jamais 2xx. 401/403/404/400 (ou rejeição do firewall) são aceitáveis.
    assertThat(statusOuRejeicao(req(HttpMethod.GET, path)))
        .as("anônimo em %s", path)
        .matches(s -> s < 200 || s > 299);
    assertThat(statusOuRejeicao(comBearer(HttpMethod.GET, path, employee)))
        .as("EMPLOYEE em %s", path)
        .matches(s -> s < 200 || s > 299);
  }

  /** O firewall do Spring Security pode rejeitar a requisição com exceção: conta como bloqueio. */
  private int statusOuRejeicao(MockHttpServletRequestBuilder b) {
    try {
      return mvc.perform(b).andReturn().getResponse().getStatus();
    } catch (Exception rejeitada) {
      return 400;
    }
  }

  @Test
  @DisplayName("Método HTTP alternativo não contorna a regra (HEAD/OPTIONS em rota de MANAGER)")
  void metodoAlternativo() throws Exception {
    usuario(1, "e@x.com", Role.EMPLOYEE, false);
    String employee = jwt(1, "e@x.com", Role.EMPLOYEE);

    assertThat(executa(comBearer(HttpMethod.HEAD, "/users/all", employee)).getStatus())
        .isEqualTo(403);
    assertThat(executa(req(HttpMethod.HEAD, "/users/all")).getStatus()).isEqualTo(401);
  }

  // ------------------------------------------------------------------------ 8. rate limit

  @Test
  @DisplayName("Rate limit real: a 11ª requisição do mesmo IP à mesma rota -> 429")
  void rateLimit() throws Exception {
    String ip = novoIp();
    int ultimo = 0;
    for (int i = 1; i <= 11; i++) {
      ultimo =
          mvc.perform(
                  MockMvcRequestBuilders.get("/clients")
                      .with(
                          r -> {
                            r.setRemoteAddr(ip);
                            return r;
                          }))
              .andReturn()
              .getResponse()
              .getStatus();
      if (i <= 10) {
        assertThat(ultimo).as("requisição %d", i).isEqualTo(401);
      }
    }
    assertThat(ultimo).isEqualTo(429);
  }

  // ----------------------------------------------------------------- 9. rastreabilidade

  @Test
  @DisplayName(
      "Toda resposta, inclusive 401/403 da cadeia, traz X-Request-Id; erro do handler traz requestId igual")
  void requestIdNaCadeiaReal() throws Exception {
    MockHttpServletResponse negada = executa(req(HttpMethod.GET, "/clients"));
    assertThat(negada.getHeader("X-Request-Id")).isNotBlank();

    usuario(1, "e@x.com", Role.EMPLOYEE, false);
    MockHttpServletResponse r =
        executa(comBearer(HttpMethod.DELETE, "/clients/1", jwt(1, "e@x.com", Role.EMPLOYEE)));
    String id = r.getHeader("X-Request-Id");
    assertThat(id).isNotBlank();
    assertThat(r.getContentAsString()).contains("\"requestId\":\"" + id + "\"");
  }

  // ------------------------------------------------------------------ 10. sem vazamento

  @Test
  @DisplayName("Respostas de segurança não expõem stack, classe, SQL ou segredo")
  void semVazamento() throws Exception {
    usuario(1, "e@x.com", Role.EMPLOYEE, false);
    String[] corpos =
        new String[] {
          executa(comBearer(HttpMethod.GET, "/clients", "lixo")).getContentAsString(),
          executa(comBearer(HttpMethod.DELETE, "/clients/1", jwt(1, "e@x.com", Role.EMPLOYEE)))
              .getContentAsString(),
          executa(comBearer(HttpMethod.GET, "/users/all", jwt(1, "e@x.com", Role.EMPLOYEE)))
              .getContentAsString(),
        };
    for (String corpo : corpos) {
      assertThat(corpo)
          .doesNotContain("com.hortifruti")
          .doesNotContain("at org.")
          .doesNotContain(SEGREDO)
          .doesNotContain("SELECT");
    }
  }
}
