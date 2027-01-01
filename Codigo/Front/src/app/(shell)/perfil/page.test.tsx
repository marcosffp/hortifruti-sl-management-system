/**
 * FRONT-014 — "Último login" mostrava a hora em que a página foi ABERTA. O backend não informa o
 * último login, então o campo não existe mais; nenhum horário é apresentado como dado real.
 */
import { render, screen } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";
import ProfilePage from "./page";

let auth: { userName: string | undefined; userRoles: string[] };

vi.mock("@/contexts/AuthContext", () => ({ useAuth: () => auth }));
vi.mock("@/components/auth/RoleGuard", () => ({
  default: ({ children }: { children: React.ReactNode }) => <>{children}</>,
}));

describe("página de perfil", () => {
  it("mostra nome e perfil reais e NÃO mostra 'Último login'", () => {
    auth = { userName: "Gestor Fake", userRoles: ["MANAGER"] };
    const { container } = render(<ProfilePage />);

    expect(screen.getByText("Gestor Fake")).toBeTruthy();
    expect(screen.getByText("Gerente")).toBeTruthy();
    expect(screen.queryByText(/último login/i)).toBeNull();
    // Nenhum horário/data (ex.: 17/12/2026, 10:00:00) pode aparecer na tela.
    expect(container.textContent).not.toMatch(/\d{1,2}\/\d{1,2}\/\d{4}/);
    expect(container.textContent).not.toMatch(/\d{1,2}:\d{2}/);
  });

  it("nome ausente e sem papéis não quebram a tela", () => {
    auth = { userName: undefined, userRoles: [] };
    render(<ProfilePage />);
    expect(screen.getByText("U")).toBeTruthy(); // inicial padrão do avatar
    expect(screen.getByText("Meu Perfil")).toBeTruthy();
  });

  it("papel desconhecido é exibido como veio (sem inventar tradução)", () => {
    auth = { userName: "Zé", userRoles: ["AUDITOR"] };
    render(<ProfilePage />);
    expect(screen.getByText("AUDITOR")).toBeTruthy();
  });
});
