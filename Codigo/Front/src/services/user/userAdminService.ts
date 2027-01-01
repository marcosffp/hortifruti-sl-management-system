import { logError, logWarn } from "@/utils/common/logger";
import { type UserRequest, userService } from "./userService";

// Interfaces para compatibilidade com a UI
interface UIUserRequest {
  name: string;
  cargo: string;
  perfil: "Gestor" | "Funcionário";
  password: string;
}

interface UIUserResponse {
  id: number;
  nome: string;
  cargo: string;
  perfil: "Gestor" | "Funcionário";
}

class UserAdminService {
  async getFormattedUsers(): Promise<UIUserResponse[]> {
    const users = await userService.getAllUsers();
    return users.map((user) => ({
      id: user.id,
      nome: user.username,
      cargo: user.position || "N/A",
      perfil:
        user.role === "MANAGER"
          ? ("Gestor" as const)
          : ("Funcionário" as const),
    }));
  }

  async createUser(userData: UIUserRequest): Promise<UIUserResponse> {
    try {
      const backendUserData: UserRequest = {
        username: userData.name,
        password: userData.password,
        position: userData.cargo,
        role: userData.perfil === "Gestor" ? "MANAGER" : "EMPLOYEE",
      };

      const result = await userService.createUser(backendUserData);

      return {
        id: result.id,
        nome: userData.name,
        cargo: userData.cargo,
        perfil: userData.perfil,
      };
    } catch (error) {
      logError("Erro ao criar usuário no backend:", error);
      throw error;
    }
  }

  async updateUser(
    id: number,
    userData: Partial<UIUserRequest>,
  ): Promise<UIUserResponse> {
    try {
      const existingUser = await this.getUserById(id);
      const backendUserData: UserRequest = {
        username: userData.name || existingUser.nome,
        password: userData.password || "",
        position: userData.cargo || existingUser.cargo,
        role: userData.perfil
          ? userData.perfil === "Gestor"
            ? "MANAGER"
            : "EMPLOYEE"
          : existingUser.perfil === "Gestor"
            ? "MANAGER"
            : "EMPLOYEE",
      };

      if (!backendUserData.username?.trim()) {
        throw new Error("Nome é obrigatório para atualização");
      }

      if (!backendUserData.role) {
        throw new Error("Role é obrigatória para atualização");
      }

      const result = await userService.updateUserById(id, backendUserData);

      const uiResponse: UIUserResponse = {
        id: result.id,
        nome: userData.name || result.username,
        cargo: userData.cargo || existingUser.cargo,
        perfil:
          result.role === "MANAGER"
            ? ("Gestor" as const)
            : ("Funcionário" as const),
      };

      return uiResponse;
    } catch (error) {
      logError("Erro detalhado ao atualizar usuário:", error);
      throw error;
    }
  }

  // Simulado - backend não tem esse endpoint
  async getUserById(id: number): Promise<UIUserResponse> {
    try {
      const users = await this.getFormattedUsers();
      const user = users.find((u) => u.id === id);
      if (!user) {
        throw new Error("Usuário não encontrado");
      }
      return user;
    } catch (error) {
      logWarn("Erro ao buscar usuário:", error);
      throw error;
    }
  }

  async deleteUser(id: number): Promise<boolean> {
    try {
      const usuario = await this.getUserById(id);
      await userService.deleteUser(usuario.nome);
      return true;
    } catch (error) {
      logError("Erro ao excluir usuário no backend:", error);
      throw error;
    }
  }
}

export const userAdminService = new UserAdminService();
export type { UIUserRequest, UIUserResponse };
