import type { Metadata } from "next";
import { Geist, Geist_Mono, Poppins } from "next/font/google";
import { headers } from "next/headers";
import { ToastContainer } from "react-toastify/unstyled";
// A variante `unstyled` não injeta <style> em runtime (a CSP bloqueia); o CSS vem desta importação.
import "react-toastify/dist/ReactToastify.css";
import "./globals.css";
import DialogBehavior from "@/components/ui/DialogBehavior";
import { AuthProvider } from "@/contexts/AuthContext";

const geistSans = Geist({
  variable: "--font-geist-sans",
  subsets: ["latin"],
});

const geistMono = Geist_Mono({
  variable: "--font-geist-mono",
  subsets: ["latin"],
});

// Títulos: antes vinha de um @import do Google Fonts no CSS (bloqueado pela CSP e sem self-host).
// O next/font baixa a fonte no build e a serve do próprio domínio (font-src 'self').
const poppins = Poppins({
  variable: "--font-poppins",
  subsets: ["latin"],
  weight: ["300", "400", "500", "600", "700", "800"],
  display: "swap",
});

export const metadata: Metadata = {
  title: "Hortifruti Santa Luzia",
};

export default async function RootLayout({
  children,
}: Readonly<{
  children: React.ReactNode;
}>) {
  await headers();

  return (
    <html lang="pt-BR">
      <head>
        <link rel="shortcut icon" href="/icon.png" type="image/x-icon" />
      </head>
      <body
        className={`${geistSans.variable} ${geistMono.variable} ${poppins.variable} antialiased`}
      >
        <AuthProvider>{children}</AuthProvider>
        <DialogBehavior />
        <ToastContainer aria-label={undefined} />
      </body>
    </html>
  );
}
