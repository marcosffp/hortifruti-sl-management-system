"use client";
import {
  BadgeDollarSign,
  BarChart,
  Bell,
  Camera,
  ChevronDown,
  CreditCard,
  Database,
  FileCode,
  Home,
  type LucideIcon,
  Receipt,
  Scale,
  ShoppingBasket,
  ShoppingCart,
  Tag,
  Truck,
  Users,
  X,
} from "lucide-react";
import Link from "next/link";
import { usePathname } from "next/navigation";
import { useEffect, useState } from "react";
import RoleGuard from "@/components/auth/RoleGuard";
import { useAuth } from "@/contexts/AuthContext";

export interface MenuItem {
  label: string;
  icon: LucideIcon;
  href: string;
  submenu?: {
    label: string;
    icon: LucideIcon;
    href: string;
    roles?: string[];
  }[];
  roles?: string[];
  hiddenInHml?: boolean;
}

export const menu: MenuItem[] = [
  {
    label: "Módulo Lançamentos",
    icon: BadgeDollarSign,
    href: "/lancamentos",
    roles: ["MANAGER"],
  },
  {
    label: "Recebimentos de cartão",
    icon: CreditCard,
    href: "/recebimentos-cartao",
    roles: ["MANAGER"],
  },
  {
    label: "Módulo Comércio",
    icon: ShoppingCart,
    href: "#",
    roles: ["MANAGER", "EMPLOYEE"],
    submenu: [
      {
        label: "Gestão de Clientes",
        icon: Users,
        href: "/comercio/clientes",
        roles: ["MANAGER", "EMPLOYEE"],
      },
      {
        label: "Cálculo de Frete",
        icon: Truck,
        href: "/comercio/frete",
        roles: ["MANAGER", "EMPLOYEE"],
      },
      {
        label: "Recomendações de Produtos",
        icon: BarChart,
        href: "/comercio/recomendacoes",
        roles: ["MANAGER"],
      },
      {
        label: "Consulta de XMLs NF",
        icon: FileCode,
        href: "/comercio/nota-fiscal-xml",
        roles: ["MANAGER"],
      },
      {
        label: "Conversão Caixa→KG",
        icon: Scale,
        href: "/comercio/conversao-caixa",
        roles: ["MANAGER"],
      },
      {
        label: "Tabela de Preços do Cliente",
        icon: Tag,
        href: "/comercio/tabela-preco-cliente",
        roles: ["MANAGER"],
      },
    ],
  },
  {
    label: "Gerenciamento de Compras",
    icon: ShoppingBasket,
    href: "/comercio/compras",
    roles: ["MANAGER", "EMPLOYEE"],
  },
  {
    label: "Capturar Nota",
    icon: Camera,
    href: "/comercio/capturar-nota",
    roles: ["MANAGER", "EMPLOYEE"],
  },
  {
    label: "Cobranças",
    icon: Receipt,
    href: "/comercio/boletos",
    roles: ["MANAGER", "EMPLOYEE"],
  },
  {
    label: "Módulo Notificações",
    icon: Bell,
    href: "/notificacoes",
    roles: ["MANAGER", "EMPLOYEE"],
    hiddenInHml: true,
  },
  {
    label: "Módulo Backup",
    icon: Database,
    href: "/backup",
    roles: ["MANAGER"],
  },
  { label: "Módulo Acesso", icon: Users, href: "/acesso", roles: ["MANAGER"] },
];

/** Rota ativa por segmento: "/comercio/clientes/novo" mantém "Gestão de Clientes" destacado. */
const isCurrent = (pathname: string, href: string) =>
  href !== "#" && (pathname === href || pathname.startsWith(`${href}/`));

const linkBase =
  "flex min-h-10 items-center gap-2 rounded-lg px-3 py-2 transition-colors";
const linkIdle = "text-gray-700 hover:bg-primary-bg hover:text-primary-dark";
const linkActive = "bg-primary text-white on-primary";

export default function Sidebar({
  open,
  onClose,
}: {
  open: boolean;
  onClose?: () => void;
}) {
  const pathname = usePathname();
  const { environment } = useAuth();
  const visibleMenu = menu.filter(
    (item) => !(item.hiddenInHml && environment === "hml"),
  );

  // O grupo que contém a página atual já nasce aberto: a pessoa vê onde está sem clicar.
  const activeGroup = visibleMenu.findIndex((item) =>
    item.submenu?.some((sub) => isCurrent(pathname, sub.href)),
  );
  const [openSubMenu, setOpenSubMenu] = useState<number | null>(
    activeGroup >= 0 ? activeGroup : null,
  );
  useEffect(() => {
    if (activeGroup >= 0) setOpenSubMenu(activeGroup);
  }, [activeGroup]);

  // Escape fecha o menu lateral no celular.
  useEffect(() => {
    if (!open) return;
    const onKeyDown = (event: KeyboardEvent) => {
      if (event.key === "Escape") onClose?.();
    };
    document.addEventListener("keydown", onKeyDown);
    return () => document.removeEventListener("keydown", onKeyDown);
  }, [open, onClose]);

  const toggleSubMenu = (index: number) =>
    setOpenSubMenu((current) => (current === index ? null : index));

  return (
    <aside
      className={`
        w-64 shrink-0 overflow-y-auto
        bg-white border-r border-[var(--neutral-300)]
        p-4
        transition-[transform,visibility] duration-300
        max-md:fixed max-md:inset-y-0 max-md:left-0 max-md:z-50 max-md:shadow-xl
        ${open ? "max-md:translate-x-0 max-md:visible" : "max-md:-translate-x-full max-md:invisible"}
      `}
    >
      <button
        type="button"
        onClick={() => onClose?.()}
        className="md:hidden absolute top-2 right-2 inline-flex h-11 w-11 items-center justify-center rounded-md text-gray-500 hover:bg-gray-100 hover:text-gray-700"
        aria-label="Fechar menu lateral"
      >
        <X size={22} aria-hidden="true" />
      </button>

      <nav
        aria-label="Menu principal"
        className="flex flex-col gap-1 mt-10 md:mt-0"
      >
        <RoleGuard roles={["MANAGER"]} ignoreRedirect={true}>
          <Link
            href="/dashboard"
            prefetch={false}
            aria-current={pathname === "/dashboard" ? "page" : undefined}
            className={`${linkBase} mb-2 ${pathname === "/dashboard" ? linkActive : linkIdle}`}
            onClick={() => onClose?.()}
          >
            <Home size={18} aria-hidden="true" />
            <span>Dashboard</span>
          </Link>
        </RoleGuard>

        {visibleMenu.map((item, i) => {
          const isSubActive = item.submenu?.some((sub) =>
            isCurrent(pathname, sub.href),
          );
          const isActive = isCurrent(pathname, item.href);
          const submenuId = `submenu-${i}`;

          return (
            <RoleGuard
              key={`menu-item-${item.label}`}
              roles={item.roles || []}
              ignoreRedirect={true}
            >
              <div className="w-full">
                {item.submenu ? (
                  <div>
                    <button
                      type="button"
                      onClick={() => toggleSubMenu(i)}
                      aria-expanded={openSubMenu === i}
                      aria-controls={submenuId}
                      className={`${linkBase} w-full justify-between ${
                        isSubActive && openSubMenu !== i
                          ? linkActive
                          : isSubActive
                            ? "font-semibold text-primary-dark hover:bg-primary-bg"
                            : linkIdle
                      }`}
                    >
                      <span className="flex items-center gap-2 text-left">
                        <item.icon size={18} aria-hidden="true" />
                        <span>{item.label}</span>
                      </span>
                      <ChevronDown
                        size={16}
                        aria-hidden="true"
                        className={`shrink-0 transition-transform ${openSubMenu === i ? "rotate-180" : ""}`}
                      />
                    </button>
                    {openSubMenu === i && (
                      <div
                        id={submenuId}
                        className="ml-7 mt-1 flex flex-col gap-0.5 border-l-2 border-green-200 pl-2"
                      >
                        {item.submenu.map((subItem) => (
                          <RoleGuard
                            key={`submenu-${item.label}-${subItem.label}`}
                            roles={subItem.roles || []}
                            ignoreRedirect={true}
                          >
                            <Link
                              href={subItem.href}
                              prefetch={false}
                              aria-current={
                                isCurrent(pathname, subItem.href)
                                  ? "page"
                                  : undefined
                              }
                              className={`${linkBase} text-sm ${
                                isCurrent(pathname, subItem.href)
                                  ? linkActive
                                  : linkIdle
                              }`}
                              onClick={() => onClose?.()}
                            >
                              <subItem.icon size={16} aria-hidden="true" />
                              <span>{subItem.label}</span>
                            </Link>
                          </RoleGuard>
                        ))}
                      </div>
                    )}
                  </div>
                ) : (
                  <Link
                    href={item.href}
                    prefetch={false}
                    aria-current={isActive ? "page" : undefined}
                    className={`${linkBase} ${isActive ? linkActive : linkIdle}`}
                    onClick={() => onClose?.()}
                  >
                    <item.icon size={18} aria-hidden="true" />
                    <span>{item.label}</span>
                  </Link>
                )}
              </div>
            </RoleGuard>
          );
        })}
      </nav>
    </aside>
  );
}
