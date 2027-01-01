package com.hortifruti.sl.hortifruti.service.user;

import com.hortifruti.sl.hortifruti.config.auth.HttpRequestUtils;
import com.hortifruti.sl.hortifruti.config.auth.TokenConfiguration;
import com.hortifruti.sl.hortifruti.dto.user.AuthRequest;
import com.hortifruti.sl.hortifruti.exception.auth.AuthException;
import com.hortifruti.sl.hortifruti.model.User;
import com.hortifruti.sl.hortifruti.repository.UserRepository;
import jakarta.annotation.PostConstruct;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class Auth {

  /**
   * Mensagem idêntica para usuário inexistente, senha incorreta e conta/IP bloqueados — evita
   * enumeration attack (descobrir quais contas existem ou quais estão sob ataque de lockout).
   */
  private static final String GENERIC_AUTH_ERROR_MESSAGE =
      "Credenciais inválidas ou acesso temporariamente restrito. Tente novamente mais tarde.";

  private final UserRepository userRepository;
  private final LoginProtectionService loginProtectionService;

  private final PasswordEncoder passwordEncoder;
  private final TokenConfiguration tokenConfiguration;

  /**
   * Hash gerado pelo próprio encoder na subida, usado só para gastar o mesmo tempo de CPU quando o
   * usuário não existe — sem isto, "usuário inexistente" respondia muito mais rápido que "senha
   * errada" (bcrypt só roda no segundo caso) e o tempo de resposta revelava quais contas existem,
   * anulando a mensagem genérica acima.
   */
  private String dummyPasswordHash;

  @PostConstruct
  void initDummyPasswordHash() {
    dummyPasswordHash = passwordEncoder.encode("senha-ficticia-sem-uso");
  }

  public AuthResult autenticar(AuthRequest authRequest, HttpServletRequest request) {
    String username = authRequest.username();
    String password = authRequest.password();
    String ip = HttpRequestUtils.resolveClientIp(request);
    String userAgent = HttpRequestUtils.resolveUserAgent(request);

    loginProtectionService.assertNotLocked(username, ip, userAgent);

    User user = userRepository.findByUsername(username);
    if (user == null) {
      passwordEncoder.matches(password, dummyPasswordHash);
      loginProtectionService.registerFailure(username, ip, userAgent, false);
      throw new AuthException(GENERIC_AUTH_ERROR_MESSAGE);
    }

    if (!passwordEncoder.matches(password, user.getPassword())) {
      loginProtectionService.registerFailure(username, ip, userAgent, true);
      throw new AuthException(GENERIC_AUTH_ERROR_MESSAGE);
    }

    loginProtectionService.registerSuccess(username, ip, userAgent);

    String token = tokenConfiguration.generateToken(user);
    return new AuthResult(token, user);
  }

  public record AuthResult(String token, User user) {}
}
