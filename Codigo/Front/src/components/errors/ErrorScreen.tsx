import type { ReactNode } from "react";
import type { UiErrorView } from "@/utils/common/uiError";

/**
 * Tela de erro padrão (apenas apresentação). Só classes de estilo (nunca `style=""`), para
 * funcionar sob a CSP sem `unsafe-inline`; sem stack trace nem detalhes internos. `digest` é o
 * identificador opaco que o Next gera, útil para o administrador casar com o log do servidor.
 */
export default function ErrorScreen({
  view,
  digest,
  fullPage = false,
  children,
}: {
  view: UiErrorView;
  digest?: string;
  fullPage?: boolean;
  children: ReactNode;
}) {
  return (
    <div
      role="alert"
      className={`flex flex-col items-center justify-center bg-gray-50 px-4 text-center ${fullPage ? "min-h-screen" : "min-h-[60vh]"}`}
    >
      <h1 className="text-2xl font-semibold text-gray-800">{view.title}</h1>
      <p className="mt-2 max-w-md text-gray-600">{view.message}</p>
      <div className="mt-6 flex flex-wrap items-center justify-center gap-3">
        {children}
      </div>
      {digest ? (
        <p className="mt-6 text-xs text-gray-500">Código: {digest}</p>
      ) : null}
    </div>
  );
}

export const primaryAction =
  "rounded-md bg-[var(--primary)] px-4 py-2 font-medium text-white hover:bg-[var(--primary-dark)]";
export const secondaryAction =
  "rounded-md border border-gray-300 px-4 py-2 font-medium text-gray-700 hover:bg-gray-100";
