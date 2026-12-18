"use client";

import RouteError from "@/components/errors/RouteError";

// Dentro do shell: cabeçalho e menu continuam na tela; só o conteúdo da página é substituído.
export default function ShellError(props: {
  error: Error & { digest?: string };
  reset: () => void;
}) {
  return <RouteError {...props} />;
}
