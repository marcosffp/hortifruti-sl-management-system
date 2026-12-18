/**
 * FRONT-014 — a lista de usuários só mostra o que o backend informa (id, usuário, cargo, perfil).
 * Antes cada usuário ganhava `cadastrado: <data de hoje>` e `status: "ativo"` inventados.
 */
import { beforeEach, describe, expect, it, vi } from "vitest";
import { userAdminService } from "./userAdminService";

const getAllUsers = vi.fn();
const createUser = vi.fn();
const updateUserById = vi.fn();
const deleteUser = vi.fn();

vi.mock("./userService", () => ({
  userService: {
    getAllUsers: (...a: unknown[]) => getAllUsers(...a),
    createUser: (...a: unknown[]) => createUser(...a),
    updateUserById: (...a: unknown[]) => updateUserById(...a),
    deleteUser: (...a: unknown[]) => deleteUser(...a),
  },
}));

beforeEach(() => {
  getAllUsers.mockReset();
  createUser.mockReset();
  updateUserById.mockReset();
  deleteUser.mockReset();
  vi.spyOn(console, "error").mockImplementation(() => {});
  vi.spyOn(console, "warn").mockImplementation(() => {});
});

describe("userAdminService", () => {
  it("getFormattedUsers devolve só campos reais (sem data de cadastro nem status inventados)", async () => {
    getAllUsers.mockResolvedValue([
      { id: 1, username: "ana", position: "Caixa", role: "EMPLOYEE" },
      { id: 2, username: "bia", position: "Dona", role: "MANAGER" },
    ]);

    const users = await userAdminService.getFormattedUsers();

    expect(users).toEqual([
      { id: 1, nome: "ana", cargo: "Caixa", perfil: "Funcionário" },
      { id: 2, nome: "bia", cargo: "Dona", perfil: "Gestor" },
    ]);
    for (const u of users) {
      expect(u).not.toHaveProperty("cadastrado");
      expect(u).not.toHaveProperty("status");
    }
  });

  it("cargo ausente vira 'N/A' (valor padrão de apresentação), sem quebrar", async () => {
    getAllUsers.mockResolvedValue([
      { id: 3, username: "cris", position: null, role: "EMPLOYEE" },
    ]);
    const [user] = await userAdminService.getFormattedUsers();
    expect(user.cargo).toBe("N/A");
  });

  it("lista vazia real continua sendo lista vazia", async () => {
    getAllUsers.mockResolvedValue([]);
    expect(await userAdminService.getFormattedUsers()).toEqual([]);
  });

  it("erro do backend propaga (não vira lista vazia)", async () => {
    getAllUsers.mockRejectedValue(new Error("HTTP 500"));
    await expect(userAdminService.getFormattedUsers()).rejects.toThrow(
      "HTTP 500",
    );
  });

  it("createUser e updateUser não fabricam data de cadastro nem status", async () => {
    createUser.mockResolvedValue({ id: 9 });
    const created = await userAdminService.createUser({
      name: "dani",
      cargo: "Caixa",
      perfil: "Funcionário",
      password: "x",
    });
    expect(created).toEqual({
      id: 9,
      nome: "dani",
      cargo: "Caixa",
      perfil: "Funcionário",
    });

    getAllUsers.mockResolvedValue([
      { id: 9, username: "dani", position: "Caixa", role: "EMPLOYEE" },
    ]);
    updateUserById.mockResolvedValue({
      id: 9,
      username: "dani",
      role: "MANAGER",
    });
    const updated = await userAdminService.updateUser(9, { perfil: "Gestor" });
    expect(updated).toEqual({
      id: 9,
      nome: "dani",
      cargo: "Caixa",
      perfil: "Gestor",
    });
  });

  it("não expõe mais estatísticas com 'último backup' inventado", () => {
    expect("getStats" in userAdminService).toBe(false);
  });
});
