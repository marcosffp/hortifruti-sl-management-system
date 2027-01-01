"use client";

import { LogOut, MenuIcon, User } from "lucide-react";
import Image from "next/image";
import Link from "next/link";
import GestorOnly from "@/components/auth/GestorOnly";
import { useAuth } from "@/contexts/AuthContext";
import HeaderBalance from "./HeaderBalance";

export default function Header({ onMenuClick }: { onMenuClick?: () => void }) {
  const { userName, logout } = useAuth();

  return (
    <header className="on-primary w-full shrink-0 border-b border-[var(--primary-dark)] bg-primary text-white">
      <div className="flex items-center justify-between gap-3 px-4 py-2.5 md:px-6 md:py-3.5">
        <div className="flex min-w-0 items-center gap-2 sm:gap-3">
          <button
            type="button"
            className="menu -ml-2 inline-flex h-11 w-11 items-center justify-center rounded-md hover:bg-white/15 md:hidden"
            onClick={onMenuClick}
            title="Menu"
            aria-label="Abrir menu"
          >
            <MenuIcon size={24} aria-hidden="true" />
          </button>
          <Image
            src="/icon.png"
            alt="Logo Hortifruti"
            width={50}
            height={50}
            className="h-10 w-10 md:h-12 md:w-12"
          />
          <div className="flex min-w-0 flex-col">
            <span className="text-base font-bold leading-tight md:text-lg">
              HORTIFRUTI
            </span>
            <span className="text-xs font-medium leading-tight md:text-sm">
              SANTA LUZIA
            </span>
          </div>
        </div>

        <div className="flex items-center gap-1 sm:gap-3">
          <GestorOnly ignoreRedirect={true}>
            <HeaderBalance />
          </GestorOnly>
          <a
            href="tel:+553136497064"
            className="hidden rounded-md px-2 py-2 text-sm hover:bg-white/15 lg:inline-block"
          >
            (31) 3649-7064
          </a>
          <Link
            href="/perfil"
            prefetch={false}
            title="Perfil"
            aria-label={userName ? `Perfil de ${userName}` : "Perfil"}
            className="flex min-h-10 items-center gap-2 rounded-md px-2 hover:bg-white/15"
          >
            <span className="flex h-8 w-8 items-center justify-center rounded-full bg-[var(--primary-dark)]">
              <User size={16} aria-hidden="true" />
            </span>
            <span className="hidden max-w-40 truncate text-sm font-medium sm:inline">
              {userName}
            </span>
          </Link>
          <button
            type="button"
            onClick={logout}
            className="flex min-h-10 items-center gap-1.5 rounded-md px-3 font-semibold transition-colors hover:bg-white/15"
          >
            <LogOut size={16} aria-hidden="true" />
            Sair
          </button>
        </div>
      </div>
    </header>
  );
}
