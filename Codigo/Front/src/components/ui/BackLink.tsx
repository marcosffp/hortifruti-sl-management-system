import { ArrowLeft } from "lucide-react";
import Link from "next/link";

/** Botão de voltar das telas de formulário: um único link (antes: <Link><Button/></Link> sem nome). */
export default function BackLink({
  href,
  label,
}: Readonly<{ href: string; label: string }>) {
  return (
    <Link
      href={href}
      aria-label={label}
      title={label}
      className="btn-outline mr-4 inline-flex h-10 w-10 shrink-0 items-center justify-center !p-0"
    >
      <ArrowLeft size={18} aria-hidden="true" />
    </Link>
  );
}
