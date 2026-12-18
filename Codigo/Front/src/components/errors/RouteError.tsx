"use client";

import Link from "next/link";
import { useEffect } from "react";
import ErrorScreen, {
  primaryAction,
  secondaryAction,
} from "@/components/errors/ErrorScreen";
import { logError } from "@/utils/common/logger";
import { classifyUiError } from "@/utils/common/uiError";

/**
 * Conteúdo dos `error.tsx`: classifica o erro, registra um resumo seguro e oferece recuperação.
 * "Tentar novamente" (`reset`) só reexecuta a renderização quando o USUÁRIO clica: não há
 * redirecionamento automático, portanto nenhum laço com o login.
 */
export default function RouteError({
  error,
  reset,
  fullPage = false,
}: {
  error: Error & { digest?: string };
  reset: () => void;
  fullPage?: boolean;
}) {
  useEffect(() => {
    logError("Erro de renderização:", error);
  }, [error]);

  const view = classifyUiError(error);

  return (
    <ErrorScreen view={view} digest={error.digest} fullPage={fullPage}>
      {view.kind === "session" ? (
        <Link href="/login" className={primaryAction}>
          Entrar novamente
        </Link>
      ) : view.kind === "permission" ? null : (
        <button type="button" onClick={reset} className={primaryAction}>
          Tentar novamente
        </button>
      )}
      <Link href="/" className={secondaryAction}>
        Ir para o início
      </Link>
    </ErrorScreen>
  );
}
