"use client";

import { type KeyboardEvent, type ReactNode, useRef } from "react";

export type TabItem<T extends string> = {
  id: T;
  label: string;
  /** Rótulo curto exibido abaixo de `lg` (o nome acessível é o que estiver visível). */
  shortLabel?: string;
  icon?: ReactNode;
};

/**
 * `folder`: abas "de pasta" no topo de um cartão (padrão); `underline`: linha sob a aba ativa
 * (modais); `pill`: botões arredondados (modal de documentos).
 */
export type TabsVariant = "folder" | "underline" | "pill";

type TabsProps<T extends string> = {
  items: TabItem<T>[];
  value: T;
  onChange: (id: T) => void;
  /** Nome da lista de abas para leitores de tela. */
  label: string;
  /** Prefixo dos ids; o painel de cada aba deve ter `id={tabPanelId(prefix, id)}`. */
  idPrefix: string;
  variant?: TabsVariant;
  /** Desabilita todas as abas (ex.: enquanto um formulário está sendo salvo). */
  disabled?: boolean;
};

const LIST_CLASS: Record<TabsVariant, string> = {
  folder: "flex w-full flex-nowrap gap-2 overflow-x-auto",
  underline:
    "mb-6 flex w-full flex-shrink-0 flex-nowrap overflow-x-auto border-b border-gray-200",
  pill: "flex w-full flex-nowrap gap-2 overflow-x-auto px-6 pt-4",
};

const TAB_BASE: Record<TabsVariant, string> = {
  folder:
    "flex shrink-0 items-center whitespace-nowrap rounded-t-lg px-4 py-2.5 font-medium transition-colors",
  underline:
    "flex shrink-0 items-center gap-2 whitespace-nowrap border-b-2 px-6 py-3 font-medium transition-colors disabled:cursor-not-allowed disabled:opacity-60",
  pill: "flex shrink-0 cursor-pointer items-center gap-2 whitespace-nowrap rounded-lg px-3 py-2 text-sm transition-colors",
};

const TAB_STATE: Record<TabsVariant, [string, string]> = {
  folder: [
    "bg-white text-primary-dark shadow-[0_-4px_6px_-1px_rgba(0,0,0,0.1),0_-2px_4px_-2px_rgba(0,0,0,0.06)]",
    "bg-gray-100 text-gray-700 hover:bg-gray-200",
  ],
  underline: [
    "border-green-500 text-green-700",
    "border-transparent text-gray-500 hover:text-gray-700",
  ],
  pill: [
    "bg-blue-800 text-white",
    "bg-gray-100 text-gray-700 hover:bg-gray-200",
  ],
};

export const tabId = (prefix: string, id: string) => `${prefix}-tab-${id}`;
export const tabPanelId = (prefix: string, id: string) =>
  `${prefix}-panel-${id}`;

/**
 * Abas com semântica completa (tablist/tab/aria-selected) e teclado: ←/→ trocam de aba, Home/End
 * vão às pontas. Em telas estreitas a lista rola na horizontal em vez de cortar abas.
 */
export default function Tabs<T extends string>({
  items,
  value,
  onChange,
  label,
  idPrefix,
  variant = "folder",
  disabled = false,
}: Readonly<TabsProps<T>>) {
  const refs = useRef<Record<string, HTMLButtonElement | null>>({});

  const move = (event: KeyboardEvent, index: number) => {
    let next = index;
    if (event.key === "ArrowRight") next = (index + 1) % items.length;
    else if (event.key === "ArrowLeft") {
      next = (index - 1 + items.length) % items.length;
    } else if (event.key === "Home") next = 0;
    else if (event.key === "End") next = items.length - 1;
    else return;
    event.preventDefault();
    const target = items[next];
    onChange(target.id);
    refs.current[target.id]?.focus();
  };

  return (
    <div role="tablist" aria-label={label} className={LIST_CLASS[variant]}>
      {items.map((item, index) => {
        const selected = item.id === value;
        return (
          <button
            key={item.id}
            ref={(el) => {
              refs.current[item.id] = el;
            }}
            type="button"
            role="tab"
            id={tabId(idPrefix, item.id)}
            aria-selected={selected}
            // Só a aba ativa aponta para o painel: telas que montam apenas o painel ativo não
            // deixam `aria-controls` apontando para um id inexistente.
            aria-controls={selected ? tabPanelId(idPrefix, item.id) : undefined}
            tabIndex={selected ? 0 : -1}
            disabled={disabled}
            onClick={() => onChange(item.id)}
            onKeyDown={(e) => move(e, index)}
            className={`${TAB_BASE[variant]} ${TAB_STATE[variant][selected ? 0 : 1]}`}
          >
            {item.icon && (
              <span
                className={`shrink-0 ${variant === "folder" ? "mr-2" : ""}`}
                aria-hidden="true"
              >
                {item.icon}
              </span>
            )}
            {item.shortLabel ? (
              <>
                <span className="hidden lg:inline">{item.label}</span>
                <span className="lg:hidden">{item.shortLabel}</span>
              </>
            ) : (
              item.label
            )}
          </button>
        );
      })}
    </div>
  );
}
