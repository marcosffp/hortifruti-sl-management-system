import Link from "next/link";
import type React from "react";
import { type ButtonProps, buttonClasses } from "./Button";

type ButtonLinkProps = Pick<
  ButtonProps,
  "variant" | "size" | "fullWidth" | "icon" | "className" | "disabled"
> & {
  href: string;
  children: React.ReactNode;
};

/**
 * Link de navegação com a aparência do `Button`. Substitui `<Link><Button/></Link>`, que é HTML
 * inválido (controle interativo dentro de outro) e criava duas paradas de Tab por ação.
 * `disabled` não existe em `<a>`: vira `aria-disabled`, sai da ordem de Tab e não navega.
 */
export default function ButtonLink({
  href,
  children,
  icon,
  disabled = false,
  variant,
  size,
  fullWidth,
  className,
}: Readonly<ButtonLinkProps>) {
  return (
    <Link
      href={href}
      className={buttonClasses({
        variant,
        size,
        fullWidth,
        disabled,
        className,
      })}
      aria-disabled={disabled || undefined}
      tabIndex={disabled ? -1 : undefined}
      onClick={(event) => {
        if (disabled) event.preventDefault();
      }}
    >
      {icon && (
        <span className="mr-2" aria-hidden="true">
          {icon}
        </span>
      )}
      {children}
    </Link>
  );
}
