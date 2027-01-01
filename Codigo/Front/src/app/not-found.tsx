import Link from "next/link";
import ErrorScreen, { primaryAction } from "@/components/errors/ErrorScreen";

export default function NotFound() {
  return (
    <ErrorScreen
      fullPage
      view={{
        kind: "unexpected",
        title: "Página não encontrada",
        message: "O endereço que você tentou abrir não existe ou foi movido.",
      }}
    >
      <Link href="/" className={primaryAction}>
        Ir para o início
      </Link>
    </ErrorScreen>
  );
}
