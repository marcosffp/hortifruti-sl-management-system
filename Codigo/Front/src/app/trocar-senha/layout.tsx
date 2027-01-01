import type { Metadata } from "next";
import "@/app/globals.css";

export const metadata: Metadata = {
  title: "Hortifruti Santa Luzia | Troca de senha",
  description: "Troque a senha temporária para continuar usando o sistema.",
};

export default function TrocarSenhaLayout({
  children,
}: Readonly<{ children: React.ReactNode }>) {
  return (
    <div className="relative min-h-screen flex flex-col overflow-hidden bg-[#d9f7e1ff]">
      <div className="relative z-10 flex-1">{children}</div>
    </div>
  );
}
