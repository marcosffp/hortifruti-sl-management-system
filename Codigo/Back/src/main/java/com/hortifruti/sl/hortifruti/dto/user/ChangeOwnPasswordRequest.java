package com.hortifruti.sl.hortifruti.dto.user;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Corpo de {@code PUT /users} — troca da PRÓPRIA senha (rota liberada durante {@code
 * mustChangePassword}, ver {@code SecurityFilter#isPasswordChangeAllowedPath}).
 *
 * <p>Quem tem a senha alterada é SEMPRE o usuário autenticado ({@code
 * UserService#changeOwnPassword} recebe a identidade do {@code Authentication}, nunca do corpo).
 * {@code username} é opcional e existe só por compatibilidade com clientes antigos que o enviam:
 * quando presente, precisa ser o do próprio autenticado, senão a chamada é recusada (403). A
 * redefinição da senha de OUTRO usuário é a rota administrativa {@code PUT /users/{id}} ({@link
 * UserUpdateRequest}), com autorização própria.
 */
public record ChangeOwnPasswordRequest(
    String username,
    @NotBlank(message = "Senha é obrigatória")
        @Size(min = 8, max = 20, message = "A senha deve ter entre 8 e 20 caracteres")
        String password) {}
