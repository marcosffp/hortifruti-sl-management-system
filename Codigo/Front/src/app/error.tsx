"use client";

import RouteError from "@/components/errors/RouteError";

// Páginas fora do shell (login, landing, pareamento, troca de senha).
export default function AppError(props: {
  error: Error & { digest?: string };
  reset: () => void;
}) {
  return <RouteError {...props} fullPage />;
}
