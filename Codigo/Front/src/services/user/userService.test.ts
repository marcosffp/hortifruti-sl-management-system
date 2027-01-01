import { beforeEach, describe, expect, it, vi } from "vitest";
import { callUrl, jsonResponse, stubFetch } from "@/test/http";
import { ApiError, ApiTransportError } from "@/utils/common/httpError";
import { userService } from "./userService";

beforeEach(() => {
  vi.spyOn(console, "error").mockImplementation(() => {});
});

describe("userService.changeOwnPassword — PUT /users (ChangeOwnPasswordRequest)", () => {
  it("envia exatamente { username, password } por PUT /users com cookies", async () => {
    const fetchMock = stubFetch(async () =>
      jsonResponse({
        id: 1,
        username: "gestor",
        position: "Admin",
        role: "MANAGER",
      }),
    );

    const result = await userService.changeOwnPassword(
      "gestor",
      "nova-senha-1",
    );

    expect(result).toEqual({
      id: 1,
      username: "gestor",
      position: "Admin",
      role: "MANAGER",
    });
    expect(callUrl(fetchMock, 0)).toBe("/api/users");
    const init = fetchMock.mock.calls[0][1] as RequestInit;
    expect(init.method).toBe("PUT");
    expect(init.credentials).toBe("include");
    expect(JSON.parse(init.body as string)).toEqual({
      username: "gestor",
      password: "nova-senha-1",
    });
  });

  it("não usa PUT /users/{id} (que o backend bloqueia durante a troca obrigatória)", async () => {
    const fetchMock = stubFetch(async () => jsonResponse({}));
    await userService.changeOwnPassword("gestor", "nova-senha-1");
    expect(callUrl(fetchMock, 0)).not.toMatch(/\/users\/\d+/);
  });

  it("400: devolve a mensagem de validação do backend (não a descarta)", async () => {
    stubFetch(async () =>
      jsonResponse(
        {
          error: "Erro de validação",
          message: "A senha deve ter entre 8 e 20 caracteres",
        },
        400,
      ),
    );
    const error = await userService
      .changeOwnPassword("gestor", "curta")
      .catch((e) => e);

    expect(error).toBeInstanceOf(ApiError);
    expect(error.status).toBe(400);
    expect(error.message).toBe("A senha deve ter entre 8 e 20 caracteres");
  });

  it("403: mantém o status (conta sem papel de gestor)", async () => {
    stubFetch(async () =>
      jsonResponse(
        {
          error: "Acesso Negado",
          message: "Você não tem permissão para acessar este recurso.",
        },
        403,
      ),
    );
    const error = await userService
      .changeOwnPassword("func", "nova-senha-1")
      .catch((e) => e);
    expect(error.status).toBe(403);
  });

  it("404: usuário inexistente", async () => {
    stubFetch(async () =>
      jsonResponse({ message: "Usuário não encontrado" }, 404),
    );
    await expect(
      userService.changeOwnPassword("x", "nova-senha-1"),
    ).rejects.toMatchObject({ status: 404, message: "Usuário não encontrado" });
  });

  it("500 sem corpo: fallback com status", async () => {
    stubFetch(async () => new Response(null, { status: 500 }));
    await expect(
      userService.changeOwnPassword("x", "nova-senha-1"),
    ).rejects.toMatchObject({
      status: 500,
      message: "Erro ao trocar a senha (HTTP 500)",
    });
  });

  it("falha de rede: propaga o erro de transporte, sem virar ApiError", async () => {
    stubFetch(async () => {
      throw new TypeError("Failed to fetch");
    });
    const error = await userService
      .changeOwnPassword("x", "nova-senha-1")
      .catch((e) => e);
    expect(error).toBeInstanceOf(ApiTransportError);
    expect((error as ApiTransportError).kind).toBe("network");
    expect(error).not.toBeInstanceOf(ApiError);
  });
});

describe("userService — demais operações preservam a mensagem do backend", () => {
  it("createUser: 400 de nome duplicado", async () => {
    stubFetch(async () =>
      jsonResponse(
        { message: "Este nome já está sendo usado por outro usuário" },
        400,
      ),
    );
    await expect(
      userService.createUser({
        username: "a",
        password: "12345678",
        position: "p",
        role: "MANAGER",
      }),
    ).rejects.toMatchObject({
      status: 400,
      message: "Este nome já está sendo usado por outro usuário",
    });
  });

  it("createUser: POST /users/register com o corpo do UserRequest", async () => {
    const fetchMock = stubFetch(async () => jsonResponse({ id: 2 }));
    await userService.createUser({
      username: "a",
      password: "12345678",
      position: "Caixa",
      role: "EMPLOYEE",
    });
    expect(callUrl(fetchMock, 0)).toBe("/api/users/register");
    expect((fetchMock.mock.calls[0][1] as RequestInit).method).toBe("POST");
  });

  it("deleteUser: 204 sem corpo é sucesso; username é codificado", async () => {
    const fetchMock = stubFetch(
      async () => new Response(null, { status: 204 }),
    );
    await expect(userService.deleteUser("a b/c")).resolves.toBeUndefined();
    expect(callUrl(fetchMock, 0)).toBe("/api/users/a%20b%2Fc");
    expect((fetchMock.mock.calls[0][1] as RequestInit).method).toBe("DELETE");
  });

  it("deleteUser: 400 'possui capturas' é repassado", async () => {
    stubFetch(async () =>
      jsonResponse(
        {
          message:
            "Não é possível excluir o usuário: ele possui capturas de nota registradas.",
        },
        400,
      ),
    );
    await expect(userService.deleteUser("x")).rejects.toMatchObject({
      message:
        "Não é possível excluir o usuário: ele possui capturas de nota registradas.",
    });
  });
});
