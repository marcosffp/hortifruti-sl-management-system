"use client";

import "./globals.css";
import { useEffect } from "react";
import ErrorScreen, {
  primaryAction,
  secondaryAction,
} from "@/components/errors/ErrorScreen";
import { logError } from "@/utils/common/logger";
import { classifyUiError } from "@/utils/common/uiError";

/**
 * Último recurso: o erro aconteceu no layout raiz, então esta tela substitui o documento inteiro
 * (por isso `<html>`/`<body>` próprios e `<a>` simples, sem o router do Next). O CSS vem do mesmo
 * arquivo global, servido de 'self': nenhum `<style>` inline, compatível com a CSP.
 */
export default function GlobalError({
  error,
  reset,
}: {
  error: Error & { digest?: string };
  reset: () => void;
}) {
  useEffect(() => {
    logError("Erro no layout raiz:", error);
  }, [error]);

  return (
    <html lang="pt-BR">
      <body>
        <ErrorScreen
          view={classifyUiError(error)}
          digest={error.digest}
          fullPage
        >
          <button type="button" onClick={reset} className={primaryAction}>
            Tentar novamente
          </button>
          <a href="/" className={secondaryAction}>
            Ir para o início
          </a>
        </ErrorScreen>
      </body>
    </html>
  );
}
