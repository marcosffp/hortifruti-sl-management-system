"use client";

import { usePathname, useRouter } from "next/navigation";
import type React from "react";
import {
  createContext,
  useCallback,
  useContext,
  useEffect,
  useRef,
  useState,
} from "react";
import { publicPages } from "@/config/publicPages";
import { PASSWORD_CHANGE_REQUIRED_EVENT } from "@/services/http/apiClient";
import type { AuthUser } from "@/services/user/authService";
import { authService, LoginError } from "@/services/user/authService";
import { logError } from "@/utils/common/logger";

/**
 * Por que o login não resultou em sessão. Cada motivo pede uma mensagem diferente ao usuário:
 * - "invalid-credentials": o backend recusou usuário/senha.
 * - "blocked": bloqueio temporário por tentativas (`retryAfter` em segundos).
 * - "network": o POST nem chegou ao backend (sem conexão, DNS, CORS).
 * - "unavailable": o backend respondeu 5xx, ou o login foi aceito mas `/auth/me` não respondeu.
 * - "session-not-established": o login foi aceito, mas `/auth/me` diz que não há sessão (cookie
 *   não gravado/enviado). NÃO é credencial inválida e NÃO deve parecer sucesso.
 */
export type LoginFailureReason =
  | "invalid-credentials"
  | "blocked"
  | "network"
  | "unavailable"
  | "session-not-established";

export interface LoginResult {
  success: boolean;
  message?: string;
  retryAfter?: number;
  reason?: LoginFailureReason;
  /** Presente (`true`) só quando a conta confirmada usa senha temporária. */
  mustChangePassword?: true;
}

interface AuthContextValue {
  isAuthenticated: boolean;
  isLoading: boolean;
  /** Login (username) do usuário autenticado; é o identificador exigido por `PUT /users`. */
  username: string;
  userName: string;
  /** Senha temporária pendente: só a tela de troca de senha pode ser usada até concluí-la. */
  mustChangePassword: boolean;
  userRoles: string[];
  environment: string;
  login: (username: string, password: string) => Promise<LoginResult>;
  logout: () => Promise<void>;
  /**
   * Chamado depois de `PUT /users` bem-sucedido. O backend revoga todas as sessões da conta ao
   * trocar a senha, então o estado local é descartado e o usuário precisa entrar de novo.
   */
  completePasswordChange: () => void;
  hasRole: (role: string) => boolean;
}

const AuthContext = createContext<AuthContextValue | null>(null);

const SILENT_REFRESH_INTERVAL_MS = 15 * 60 * 1000;

/**
 * Atraso entre tentativas quando `/auth/me`/`/auth/refresh` respondem "unavailable" (5xx, 429,
 * erro de rede/timeout — ex.: cold start do Railway). Crescente e com poucas tentativas: o
 * suficiente para atravessar uma instabilidade curta sem martelar o backend nem prender o usuário
 * numa tela de carregamento por tempo demais — se todas as tentativas falharem, mantemos o último
 * estado de sessão conhecido (nunca deslogamos por indisponibilidade) e paramos de tentar até a
 * próxima navegação ou o próximo refresh silencioso reativar a checagem.
 */
const UNAVAILABLE_RETRY_DELAYS_MS = [2000, 5000, 10000];

/**
 * Depois de um POST /auth aceito, `/auth/me` é consultado para CONFIRMAR a sessão. Se o backend
 * não responder (5xx/rede), tenta de novo algumas vezes, em intervalo curto: o usuário está
 * parado na tela de login esperando, ao contrário da checagem de fundo acima.
 */
const LOGIN_CONFIRM_RETRY_DELAYS_MS = [500, 1500];

const LOGIN_MESSAGES = {
  network:
    "Não foi possível conectar ao servidor. Verifique sua conexão e tente novamente.",
  unavailable:
    "O servidor está indisponível no momento. Tente novamente em instantes.",
  unconfirmed:
    "O login foi aceito, mas não foi possível confirmar sua sessão. Tente novamente em instantes.",
  notEstablished:
    "O login foi aceito, mas a sessão não foi estabelecida. Verifique se o navegador aceita cookies deste site e tente novamente.",
} as const;

function loginFailureFromError(error: unknown): LoginResult {
  if (error instanceof LoginError) {
    if (error.status !== undefined && error.status >= 500) {
      return {
        success: false,
        reason: "unavailable",
        message: LOGIN_MESSAGES.unavailable,
      };
    }
    const blocked =
      typeof error.retryAfter === "number" && error.retryAfter > 0;
    return {
      success: false,
      reason: blocked ? "blocked" : "invalid-credentials",
      message: error.message,
      retryAfter: error.retryAfter,
    };
  }
  return {
    success: false,
    reason: "network",
    message: LOGIN_MESSAGES.network,
  };
}

function sleep(ms: number): Promise<void> {
  return new Promise((resolve) => setTimeout(resolve, ms));
}

export function AuthProvider({ children }: { children: React.ReactNode }) {
  const router = useRouter();
  const pathname = usePathname();
  const [isAuthenticated, setIsAuthenticated] = useState<boolean>(false);
  const [isLoading, setIsLoading] = useState<boolean>(true);
  const [username, setUsername] = useState<string>("");
  const [userName, setUserName] = useState<string>("");
  const [mustChangePassword, setMustChangePassword] = useState<boolean>(false);
  const [userRoles, setUserRoles] = useState<string[]>([]);
  const [environment, setEnvironment] = useState<string>("");

  // Cada chamada de checkAuth ganha um número de geração; se uma checagem mais nova começar
  // (troca de rota) enquanto uma mais antiga ainda está no meio do laço de retry, a antiga se
  // reconhece como obsoleta e para de aplicar estado — sem isso, uma resposta atrasada de uma
  // checagem já abandonada poderia sobrescrever o resultado (correto) da checagem mais recente.
  const checkGeneration = useRef(0);

  /**
   * `isLoading` só liga para a PRIMEIRA checagem da vida do app (carregamento inicial / F5 no
   * navegador) — é o que os gates de render (`AuthGuard`, `RoleGuard`) usam pra decidir se já dá
   * pra mostrar algo. As rechecagens disparadas por troca de rota depois disso são silenciosas: se
   * concluírem "não autenticado", `isAuthenticated` vira `false` e o próprio `AuthGuard` redireciona
   * na hora — sem precisar apagar a tela inteira a cada clique enquanto a resposta não chega. Sem
   * este `ref`, toda navegação piscava a tela em branco (cabeçalho, menu e tudo) até a resposta de
   * `/auth/me` voltar, mesmo no caminho feliz em que a sessão continua perfeitamente válida.
   */
  const hasCompletedFirstCheck = useRef(false);

  const applyUser = useCallback((user: AuthUser | null) => {
    setIsAuthenticated(!!user);
    setUsername(user?.username ?? "");
    setUserName(user?.name ?? "");
    setMustChangePassword(user?.mustChangePassword === true);
    setUserRoles(user?.roles ?? []);
    setEnvironment(user?.environment ?? "");
  }, []);

  const checkAuth = useCallback(async () => {
    const myGeneration = ++checkGeneration.current;
    const isPublicPage = publicPages.includes(pathname);
    const isCurrent = () => checkGeneration.current === myGeneration;

    if (!hasCompletedFirstCheck.current) {
      setIsLoading(true);
    }

    const finish = (user: AuthUser | null) => {
      applyUser(user);
      setIsLoading(false);
      hasCompletedFirstCheck.current = true;
    };

    for (let attempt = 0; ; attempt++) {
      const meResult = await authService.me();
      if (!isCurrent()) return;

      if (meResult.status === "authenticated") {
        finish(meResult.user);
        return;
      }

      if (meResult.status === "unauthenticated") {
        if (isPublicPage) {
          finish(null);
          return;
        }

        const refreshResult = await authService.refresh();
        if (!isCurrent()) return;

        if (refreshResult.status === "authenticated") {
          finish(refreshResult.user);
          return;
        }

        if (refreshResult.status === "unauthenticated") {
          finish(null);
          return;
        }

        // refresh "unavailable" -> cai no retry abaixo, igual a me() indisponível
      }

      if (attempt >= UNAVAILABLE_RETRY_DELAYS_MS.length) {
        // Desiste por agora sem mexer em isAuthenticated/userName/etc — indisponibilidade
        // transitória nunca deve ser tratada como logout (achado F1 da auditoria de sessão).
        setIsLoading(false);
        hasCompletedFirstCheck.current = true;
        return;
      }
      await sleep(UNAVAILABLE_RETRY_DELAYS_MS[attempt]);
      if (!isCurrent()) return;
    }
  }, [pathname, applyUser]);

  useEffect(() => {
    checkAuth();
  }, [checkAuth]);

  // O backend pode recusar uma chamada com 403 PASSWORD_CHANGE_REQUIRED (ex.: a aba ficou aberta e
  // a conta foi marcada depois). O interceptor avisa; reconsultamos /auth/me, que traz a flag.
  useEffect(() => {
    const handler = () => {
      checkAuth();
    };
    window.addEventListener(PASSWORD_CHANGE_REQUIRED_EVENT, handler);
    return () =>
      window.removeEventListener(PASSWORD_CHANGE_REQUIRED_EVENT, handler);
  }, [checkAuth]);

  // Refresh silencioso periódico enquanto autenticado: mantém o access token fresco durante uso
  // contínuo, sem depender só da renovação reativa em erro. O resultado é intencionalmente
  // ignorado aqui (fire-and-forget) — se a sessão realmente tiver morrido, a próxima navegação
  // (checkAuth acima) ou a próxima chamada de API (apiClient) vão notar e agir.
  useEffect(() => {
    if (!isAuthenticated) return;

    const intervalId = setInterval(() => {
      authService.refresh();
    }, SILENT_REFRESH_INTERVAL_MS);

    return () => clearInterval(intervalId);
  }, [isAuthenticated]);

  const login = async (
    username: string,
    password: string,
  ): Promise<LoginResult> => {
    setIsLoading(true);
    // Invalida qualquer checagem de fundo ainda em andamento (ex.: a da carga inicial da página de
    // login): uma resposta "sem sessão" anterior ao login não pode sobrescrever o resultado dele.
    const myGeneration = ++checkGeneration.current;
    try {
      try {
        await authService.login({ username, password });
      } catch (error) {
        logError("Erro ao fazer login:", error);
        return loginFailureFromError(error);
      }

      // O 2xx do POST /auth só prova que as credenciais foram aceitas. O usuário só é dado como
      // autenticado se `/auth/me` CONFIRMAR a sessão (FRONT-019). `fresh`: nunca reaproveita uma
      // consulta iniciada antes do login.
      for (let attempt = 0; ; attempt++) {
        const me = await authService.me({ fresh: true });

        if (me.status === "authenticated") {
          if (checkGeneration.current === myGeneration) {
            applyUser(me.user);
            hasCompletedFirstCheck.current = true;
          }
          return me.user.mustChangePassword === true
            ? { success: true, mustChangePassword: true }
            : { success: true };
        }

        if (me.status === "unauthenticated") {
          logError("Login aceito, mas /auth/me não confirmou a sessão");
          return {
            success: false,
            reason: "session-not-established",
            message: LOGIN_MESSAGES.notEstablished,
          };
        }

        if (attempt >= LOGIN_CONFIRM_RETRY_DELAYS_MS.length) {
          return {
            success: false,
            reason: "unavailable",
            message: LOGIN_MESSAGES.unconfirmed,
          };
        }
        await sleep(LOGIN_CONFIRM_RETRY_DELAYS_MS[attempt]);
      }
    } finally {
      setIsLoading(false);
    }
  };

  const completePasswordChange = () => {
    // Invalida também uma checagem em andamento, para ela não reaplicar o usuário antigo.
    checkGeneration.current++;
    applyUser(null);
  };

  const logout = async () => {
    // Invalida checagens de sessão em andamento: uma resposta que chegue durante o logout não pode
    // reaplicar o usuário que está saindo.
    checkGeneration.current++;
    await authService.logout();
    setIsAuthenticated(false);
    setUsername("");
    setMustChangePassword(false);
    setUserName("");
    setUserRoles([]);
    setEnvironment("");
    router.push("/login");
  };

  const hasRole = (role: string): boolean => {
    return userRoles.includes(role);
  };

  return (
    <AuthContext.Provider
      value={{
        isAuthenticated,
        isLoading,
        username,
        userName,
        mustChangePassword,
        userRoles,
        environment,
        login,
        logout,
        completePasswordChange,
        hasRole,
      }}
    >
      {children}
    </AuthContext.Provider>
  );
}

export function useAuth(): AuthContextValue {
  const context = useContext(AuthContext);
  if (!context) {
    throw new Error("useAuth deve ser usado dentro de um AuthProvider");
  }
  return context;
}
