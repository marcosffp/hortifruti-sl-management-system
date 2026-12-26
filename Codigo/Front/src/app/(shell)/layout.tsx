"use client";

import { useState } from "react";
import AuthGuard from "@/components/auth/AuthGuard";
import Header from "@/components/layout/Header";
import Sidebar from "@/components/layout/Sidebar";

export default function RootLayout({
  children,
}: Readonly<{
  children: React.ReactNode;
}>) {
  const [sidebarOpen, setSidebarOpen] = useState(false);

  return (
    <AuthGuard>
      <div className="flex flex-col h-screen">
        <a
          href="#conteudo"
          className="on-primary sr-only focus:not-sr-only focus:fixed focus:left-2 focus:top-2 focus:z-[100] focus:rounded-md focus:bg-primary focus:px-4 focus:py-2 focus:text-white"
        >
          Pular para o conteúdo
        </a>
        <Header onMenuClick={() => setSidebarOpen(true)} />
        <div className="flex min-h-0 flex-1 overflow-hidden">
          <Sidebar open={sidebarOpen} onClose={() => setSidebarOpen(false)} />

          <button
            type="button"
            className={`md:hidden fixed inset-0 bg-black/50 z-40 transition-opacity cursor-default ${sidebarOpen ? "opacity-100" : "opacity-0 pointer-events-none"}`}
            onClick={() => setSidebarOpen(false)}
            aria-hidden={!sidebarOpen}
            tabIndex={sidebarOpen ? 0 : -1}
            aria-label="Fechar menu lateral"
          />

          {/*
            Só aplica translate enquanto o menu está aberto. Qualquer transform/translate
            (inclusive translate-x-0, que no Tailwind v4 vira `translate: 0 0`) transforma o
            <main> no containing block dos elementos `position: fixed` lá dentro — e aí todos
            os modais/overlays (fixed inset-0) passavam a se ancorar no topo do conteúdo
            rolado em vez da tela, abrindo fora da área visível no celular.
          */}
          <main
            id="conteudo"
            tabIndex={-1}
            className={`
              flex-1 min-w-0 overflow-y-auto bg-[var(--surface-page)]
              transition-[translate] duration-300
              ${sidebarOpen ? "max-md:translate-x-64" : ""}
            `}
            aria-label="Conteúdo principal"
          >
            {children}
          </main>
        </div>
      </div>
    </AuthGuard>
  );
}
