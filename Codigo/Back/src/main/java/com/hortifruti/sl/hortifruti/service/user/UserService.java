package com.hortifruti.sl.hortifruti.service.user;

import com.hortifruti.sl.hortifruti.dto.user.ChangeOwnPasswordRequest;
import com.hortifruti.sl.hortifruti.dto.user.UserRequest;
import com.hortifruti.sl.hortifruti.dto.user.UserResponse;
import com.hortifruti.sl.hortifruti.dto.user.UserUpdateRequest;
import com.hortifruti.sl.hortifruti.dto.user.UsersCountResponse;
import com.hortifruti.sl.hortifruti.exception.user.UserException;
import com.hortifruti.sl.hortifruti.mapper.user.UserMapper;
import com.hortifruti.sl.hortifruti.model.Role;
import com.hortifruti.sl.hortifruti.model.User;
import com.hortifruti.sl.hortifruti.repository.UserRepository;
import java.util.List;
import lombok.AllArgsConstructor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@AllArgsConstructor
public class UserService {

  private static final int PASSWORD_MIN_LENGTH = 8;
  private static final int PASSWORD_MAX_LENGTH = 20;

  private final UserRepository userRepository;
  private final UserMapper userMapper;
  private final PasswordEncoder passwordEncoder;
  private final RefreshTokenService refreshTokenService;

  public UserResponse saveUser(UserRequest userRequest) {
    User user = userMapper.toUser(userRequest);
    user.setPassword(passwordEncoder.encode(userRequest.password()));
    User savedUser = userRepository.save(user);
    return userMapper.toUserResponse(savedUser);
  }

  /**
   * Troca a senha do usuário AUTENTICADO. A identidade vem do {@code Authentication} ({@code
   * authenticatedUsername}); o {@code username} do corpo, se vier, só é conferido: um valor
   * diferente é tentativa de alterar a senha de terceiros e vira 403, sem tocar em nenhum dado.
   * Revoga as sessões e limpa {@code mustChangePassword} (ver {@link #changePassword}).
   */
  @Transactional
  public UserResponse changeOwnPassword(
      String authenticatedUsername, ChangeOwnPasswordRequest request) {
    if (authenticatedUsername == null || authenticatedUsername.isBlank()) {
      throw new AccessDeniedException("Usuário não autenticado");
    }
    String informed = request.username();
    if (informed != null && !informed.isBlank() && !informed.equals(authenticatedUsername)) {
      throw new AccessDeniedException(
          "A senha de outro usuário não pode ser alterada por esta rota");
    }

    User user = userRepository.findByUsername(authenticatedUsername);
    if (user == null) {
      throw new UserException("Usuário não encontrado");
    }

    changePassword(user, request.password());
    User updatedUser = userRepository.save(user);
    return userMapper.toUserResponse(updatedUser);
  }

  @Transactional
  public UserResponse updateUserById(Long id, UserUpdateRequest userRequest) {
    User user = userRepository.findById(id).orElse(null);
    if (user == null) {
      throw new UserException("Usuário não encontrado");
    }

    if (userRequest.username() != null && !userRequest.username().trim().isEmpty()) {
      User existingUser = userRepository.findByUsername(userRequest.username());
      if (existingUser != null && !existingUser.getId().equals(id)) {
        throw new UserException("Este nome já está sendo usado por outro usuário");
      }
      user.setUsername(userRequest.username());
    }

    if (userRequest.password() != null && !userRequest.password().trim().isEmpty()) {
      changePassword(user, userRequest.password());
    }

    if (userRequest.role() != null) {
      user.setRole(userRequest.role());
    }

    User updatedUser = userRepository.save(user);
    return userMapper.toUserResponse(updatedUser);
  }

  /**
   * Trim + valida o tamanho (mesmo intervalo de {@link UserRequest#password()}), codifica e limpa
   * {@code mustChangePassword} — troca de senha bem-sucedida é exatamente a condição que satisfaz
   * essa flag (ver {@code UserInitializer#createBootstrapManager}). Centralizado aqui porque {@code
   * updateUser} e {@code updateUserById} precisam da mesma regra.
   */
  private void changePassword(User user, String rawPassword) {
    String password = normalizeAndValidatePassword(rawPassword);
    user.setPassword(passwordEncoder.encode(password));
    user.setMustChangePassword(false);
    // Os access tokens já emitidos caem sozinhos (versão da credencial no JWT, ver
    // User#getCredentialVersion); os refresh tokens precisam ser revogados explicitamente.
    // Roda na mesma transação do save: ou a senha muda e as sessões caem, ou nada muda.
    refreshTokenService.revokeAllForUser(user.getId());
  }

  /**
   * Regra única de senha (trim + tamanho 8–20), usada também pelo bootstrap do administrador
   * inicial. A mensagem da exceção cita só os limites, nunca o valor recebido.
   */
  public static String normalizeAndValidatePassword(String rawPassword) {
    String password = rawPassword == null ? "" : rawPassword.trim();
    if (password.length() < PASSWORD_MIN_LENGTH || password.length() > PASSWORD_MAX_LENGTH) {
      throw new UserException(
          "A senha deve ter entre "
              + PASSWORD_MIN_LENGTH
              + " e "
              + PASSWORD_MAX_LENGTH
              + " caracteres");
    }
    return password;
  }

  public void deleteUser(String username) {
    User user = userRepository.findByUsername(username);
    if (user == null) throw new UserException("Usuário não encontrado");
    try {
      userRepository.deleteById(user.getId());
    } catch (org.springframework.dao.DataIntegrityViolationException e) {
      // FK RESTRICT de capturas_nota_pendentes.usuario_id: a autoria de capturas de nota é
      // histórico e não pode ficar sem usuário.
      throw new UserException(
          "Não é possível excluir o usuário: ele possui capturas de nota registradas.");
    }
  }

  public List<UserResponse> getUsersByRole(Role role) {
    return userRepository.findByRole(role).stream().map(userMapper::toUserResponse).toList();
  }

  public List<UserResponse> getAllUsers() {
    return userRepository.findAll().stream().map(userMapper::toUserResponse).toList();
  }

  public UsersCountResponse getUsersCountResponse() {
    return new UsersCountResponse(
        userRepository.getUsersCount(),
        userRepository.getUsersCountByRole(Role.MANAGER),
        userRepository.getUsersCountByRole(Role.EMPLOYEE));
  }
}
