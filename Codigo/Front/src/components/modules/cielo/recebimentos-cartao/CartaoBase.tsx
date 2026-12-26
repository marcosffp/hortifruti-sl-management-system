import type React from "react";

interface CartaoBaseProps {
  titulo?: React.ReactNode;
  apoio?: React.ReactNode;
  /** Borda de destaque (ex.: "Precisa de atenção"). */
  destaque?: "atencao";
  children: React.ReactNode;
}

/** Cartão branco de cantos arredondados, no mesmo padrão das outras telas. */
export default function CartaoBase({
  titulo,
  apoio,
  destaque,
  children,
}: CartaoBaseProps) {
  return (
    <section
      className={`bg-white rounded-lg shadow-sm p-4 sm:p-6 ${
        destaque === "atencao" ? "border-2 border-yellow-400" : ""
      }`}
    >
      {titulo && (
        <h2 className="text-lg font-semibold text-gray-800 flex items-center gap-2">
          {titulo}
        </h2>
      )}
      {apoio && <p className="text-sm text-gray-600 mt-1">{apoio}</p>}
      <div className={titulo || apoio ? "mt-4" : ""}>{children}</div>
    </section>
  );
}

/** Selo com texto (não depende só de cor). */
export function Selo({
  children,
  cor,
  title,
}: {
  children: React.ReactNode;
  cor: "amarelo" | "verde" | "vermelho" | "cinza";
  title?: string;
}) {
  const cores = {
    amarelo: "bg-yellow-100 text-yellow-800",
    verde: "bg-green-100 text-green-800",
    vermelho: "bg-red-100 text-red-800",
    cinza: "bg-gray-100 text-gray-700",
  } as const;
  return (
    <span
      title={title}
      className={`inline-block rounded-full px-2 py-0.5 text-xs font-medium whitespace-nowrap ${cores[cor]}`}
    >
      {children}
    </span>
  );
}
