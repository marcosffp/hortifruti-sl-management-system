"use client";

import { API_BASE_URL } from "@/config/api";
import { apiFetch } from "@/services/http/apiClient";
import { readApiError } from "@/utils/common/httpError";
import { getAuthHeaders } from "@/utils/common/httpUtils";
import { logError } from "@/utils/common/logger";

interface UserRequest {
  username: string;
  password: string;
  position: string;
  role: "MANAGER" | "EMPLOYEE";
}

interface UserResponse {
  id: number;
  username: string;
  position: string;
  role: "MANAGER" | "EMPLOYEE";
}

class UserService {
  private baseURL = API_BASE_URL;

  async createUser(userData: UserRequest): Promise<UserResponse> {
    try {
      const response = await apiFetch(`${this.baseURL}/users/register`, {
        method: "POST",
        headers: getAuthHeaders(),
        body: JSON.stringify(userData),
      });

      if (!response.ok) {
        throw await readApiError(response, "Erro ao criar usuário");
      }

      return await response.json();
    } catch (error) {
      logError("Falha ao criar usuário:", error);
      throw error;
    }
  }

  async getAllUsers(): Promise<UserResponse[]> {
    try {
      const response = await apiFetch(`${this.baseURL}/users/all`, {
        method: "GET",
        headers: getAuthHeaders(),
        cache: "no-store",
      });

      if (!response.ok) {
        throw await readApiError(response, "Erro ao buscar usuários");
      }

      return await response.json();
    } catch (error) {
      logError("Falha ao obter usuários:", error);
      throw error;
    }
  }

  // Buscar usuário por username (não há endpoint por ID no backend)
  async getUserByUsername(username: string): Promise<UserResponse | null> {
    try {
      const users = await this.getAllUsers();
      return users.find((user) => user.username === username) || null;
    } catch (error) {
      logError("Falha ao obter usuário:", error);
      throw error;
    }
  }

  /**
   * Troca da senha da própria conta: `PUT /users` com `{ username, password }` (ChangeOwnPasswordRequest).
   * É a única rota de escrita liberada pelo backend enquanto `mustChangePassword` for true. O backend
   * aplica trim + 8–20 caracteres, derruba TODAS as sessões da conta (refresh tokens revogados e
   * access tokens invalidados) e responde com o `UserResponse` sem emitir novos cookies.
   */
  async changeOwnPassword(
    username: string,
    password: string,
  ): Promise<UserResponse> {
    const response = await apiFetch(`${this.baseURL}/users`, {
      method: "PUT",
      headers: getAuthHeaders(),
      body: JSON.stringify({ username, password }),
    });

    if (!response.ok) {
      throw await readApiError(response, "Erro ao trocar a senha");
    }

    return await response.json();
  }

  async updateUserById(
    id: number,
    userData: UserRequest,
  ): Promise<UserResponse> {
    try {
      const response = await apiFetch(`${this.baseURL}/users/${id}`, {
        method: "PUT",
        headers: getAuthHeaders(),
        body: JSON.stringify(userData),
      });

      if (!response.ok) {
        throw await readApiError(response, "Erro ao atualizar usuário");
      }

      return await response.json();
    } catch (error) {
      logError("Falha ao atualizar usuário:", error);
      throw error;
    }
  }

  async deleteUser(username: string): Promise<void> {
    try {
      const response = await apiFetch(
        `${this.baseURL}/users/${encodeURIComponent(username)}`,
        {
          method: "DELETE",
          headers: getAuthHeaders(),
        },
      );

      if (!response.ok) {
        throw await readApiError(response, "Erro ao excluir usuário");
      }
    } catch (error) {
      logError("Falha ao excluir usuário:", error);
      throw error;
    }
  }
}

export const userService = new UserService();
export type { UserRequest, UserResponse };
