import {
  isAbortError,
  isInvalidResponseError,
  isNetworkError,
  isOutcomeUncertain,
  isTimeoutError,
} from "@/utils/common/httpError";

export interface ErrorType {
  message: string;
  code?: number;
}

export function isErrorType(error: unknown): error is ErrorType {
  return (
    typeof error === "object" &&
    error !== null &&
    typeof (error as ErrorType).message === "string"
  );
}

export function getErrorMessage(error: unknown): string {
  // Escrita sem resposta: pode ter sido processada. Nunca sugerir "tente novamente" aqui.
  if (isOutcomeUncertain(error)) {
    return "Não foi possível confirmar se a operação foi concluída. Verifique o resultado antes de repetir a ação.";
  }
  if (isAbortError(error)) {
    return "Operação cancelada.";
  }
  if (isInvalidResponseError(error)) {
    return error.message;
  }
  // Falhas sem resposta HTTP não podem ser confundidas com erro do servidor nem com sessão expirada.
  if (isNetworkError(error)) {
    return "Não foi possível conectar ao servidor. Verifique sua conexão e tente novamente.";
  }
  if (isTimeoutError(error)) {
    return "O servidor demorou demais para responder. Tente novamente.";
  }
  if (isErrorType(error)) {
    return error.message;
  }
  return "Erro desconhecido";
}
