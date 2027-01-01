import {
  isApiError,
  isNetworkError,
  isTimeoutError,
} from "@/utils/common/httpError";

/**
 * Tipos de falha que a tela de erro distingue. Cada um pede uma mensagem e uma ação diferentes:
 * - "session": sessão expirada/inválida (401) -> entrar de novo (NUNCA um redirecionamento
 *   automático: evita laços entre a tela de erro e o login);
 * - "permission": sem permissão (403);
 * - "backend": o servidor respondeu com erro (5xx) ou não respondeu a tempo/rede;
 * - "unexpected": erro de renderização ou qualquer outra coisa inesperada.
 */
export type UiErrorKind = "session" | "permission" | "backend" | "unexpected";

export interface UiErrorView {
  kind: UiErrorKind;
  title: string;
  message: string;
}

/**
 * Converte qualquer erro em texto SEGURO para a tela. Nunca usa `error.message` de erros
 * inesperados (podem trazer detalhes internos, caminhos ou dados): só mensagens fixas.
 */
export function classifyUiError(error: unknown): UiErrorView {
  if (isApiError(error)) {
    if (error.status === 401) {
      return {
        kind: "session",
        title: "Sua sessão expirou",
        message: "Entre novamente para continuar.",
      };
    }
    if (error.status === 403) {
      return {
        kind: "permission",
        title: "Sem permissão",
        message: "Você não tem permissão para acessar este conteúdo.",
      };
    }
    if (error.status >= 500) {
      return {
        kind: "backend",
        title: "Serviço indisponível",
        message:
          "O servidor não conseguiu responder agora. Tente novamente em instantes.",
      };
    }
  }
  if (isNetworkError(error) || isTimeoutError(error)) {
    return {
      kind: "backend",
      title: "Sem conexão com o servidor",
      message:
        "Não foi possível falar com o servidor. Verifique sua conexão e tente novamente.",
    };
  }
  return {
    kind: "unexpected",
    title: "Algo deu errado",
    message:
      "Não foi possível exibir esta página. Tente novamente; se o problema continuar, avise o administrador.",
  };
}
