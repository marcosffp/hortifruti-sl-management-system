/**
 * Tela de login (FRONT-019): só navega e só anuncia "login realizado" quando o AuthContext
 * devolve sucesso CONFIRMADO; cada motivo de falha mostra a mensagem do próprio motivo.
 */
import { fireEvent, render, screen, waitFor } from "@testing-library/react";
import { beforeEach, describe, expect, it, vi } from "vitest";
import type { LoginResult } from "@/contexts/AuthContext";
import Login from "./page";

const routerMock = { push: vi.fn(), replace: vi.fn() };
const loginMock = vi.fn<(u: string, p: string) => Promise<LoginResult>>();
const showError = vi.fn();
const showSuccess = vi.fn();

vi.mock("next/navigation", () => ({
  useRouter: () => routerMock,
}));
vi.mock("next/image", () => ({
  // biome-ignore lint/performance/noImgElement: mock de teste do next/image
  default: (props: { alt: string }) => <img alt={props.alt} />,
}));
vi.mock("@/contexts/AuthContext", () => ({
  useAuth: () => ({ login: loginMock, isLoading: false }),
}));
vi.mock("@/utils/common/toastUtils", () => ({
  showError: (...a: unknown[]) => showError(...a),
  showSuccess: (...a: unknown[]) => showSuccess(...a),
}));

beforeEach(() => {
  routerMock.push.mockReset();
  routerMock.replace.mockReset();
  loginMock.mockReset();
  showError.mockReset();
  showSuccess.mockReset();
  vi.spyOn(console, "error").mockImplementation(() => {});
});

async function submit() {
  render(<Login />);
  fireEvent.change(screen.getByLabelText("Usuário"), {
    target: { value: "gestor" },
  });
  fireEvent.change(screen.getByLabelText("Senha"), {
    target: { value: "senha-fake" },
  });
  fireEvent.click(screen.getByRole("button", { name: /entrar no sistema/i }));
  await waitFor(() => expect(loginMock).toHaveBeenCalled());
}

describe("página de login", () => {
  it("sessão confirmada: avisa e navega para /", async () => {
    loginMock.mockResolvedValue({ success: true });
    await submit();

    await waitFor(() => expect(routerMock.push).toHaveBeenCalledWith("/"));
    expect(showSuccess).toHaveBeenCalledWith("Login realizado com sucesso!");
    expect(showError).not.toHaveBeenCalled();
    expect(loginMock).toHaveBeenCalledWith("gestor", "senha-fake");
  });

  it("senha temporária confirmada: também navega (o AuthGuard leva a /trocar-senha)", async () => {
    loginMock.mockResolvedValue({ success: true, mustChangePassword: true });
    await submit();

    await waitFor(() => expect(routerMock.push).toHaveBeenCalledWith("/"));
    expect(showError).not.toHaveBeenCalled();
  });

  it("REGRESSÃO: sessão não estabelecida NÃO mostra 'login realizado' nem navega", async () => {
    loginMock.mockResolvedValue({
      success: false,
      reason: "session-not-established",
      message: "O login foi aceito, mas a sessão não foi estabelecida.",
    });
    await submit();

    await waitFor(() => expect(showError).toHaveBeenCalled());
    expect(showError.mock.calls[0][0]).toMatch(/sessão não foi estabelecida/i);
    expect(showSuccess).not.toHaveBeenCalled();
    expect(routerMock.push).not.toHaveBeenCalled();
  });

  it("backend indisponível: mostra a indisponibilidade, não 'verifique suas credenciais'", async () => {
    loginMock.mockResolvedValue({
      success: false,
      reason: "unavailable",
      message:
        "O servidor está indisponível no momento. Tente novamente em instantes.",
    });
    await submit();

    await waitFor(() => expect(showError).toHaveBeenCalled());
    expect(showError.mock.calls[0][0]).toMatch(/indispon/i);
    expect(showError.mock.calls[0][0]).not.toMatch(/credenciais/i);
    expect(routerMock.push).not.toHaveBeenCalled();
  });

  it("rede caída: mostra a mensagem de conexão", async () => {
    loginMock.mockResolvedValue({
      success: false,
      reason: "network",
      message: "Não foi possível conectar ao servidor.",
    });
    await submit();

    await waitFor(() => expect(showError).toHaveBeenCalled());
    expect(showError.mock.calls[0][0]).toMatch(/conectar/i);
  });

  it("credenciais inválidas: mensagem do backend", async () => {
    loginMock.mockResolvedValue({
      success: false,
      reason: "invalid-credentials",
      message: "Usuário ou senha inválidos",
    });
    await submit();

    await waitFor(() =>
      expect(showError).toHaveBeenCalledWith("Usuário ou senha inválidos"),
    );
    expect(routerMock.push).not.toHaveBeenCalled();
  });

  it("bloqueio temporário: desabilita o botão com a contagem regressiva", async () => {
    loginMock.mockResolvedValue({
      success: false,
      reason: "blocked",
      message: "Aguarde",
      retryAfter: 90,
    });
    await submit();

    const botao = await screen.findByRole("button", {
      name: /tente novamente em 1:30/i,
    });
    expect((botao as HTMLButtonElement).disabled).toBe(true);
  });

  it("não guarda senha, token nem usuário em localStorage/sessionStorage/URL", async () => {
    loginMock.mockResolvedValue({ success: true });
    await submit();
    await waitFor(() => expect(routerMock.push).toHaveBeenCalled());

    const dump =
      JSON.stringify({ ...localStorage }) +
      JSON.stringify({ ...sessionStorage });
    expect(dump).not.toContain("senha-fake");
    expect(window.location.href).not.toContain("senha-fake");
    expect(String(routerMock.push.mock.calls[0][0])).not.toContain(
      "senha-fake",
    );
  });
});
