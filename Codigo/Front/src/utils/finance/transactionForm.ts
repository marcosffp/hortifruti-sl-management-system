/**
 * Valor a enviar no campo de um formulário que parte de um dado existente: se o usuário não
 * mexeu (o texto digitado é igual ao original, tratando `null` como vazio), devolve o ORIGINAL
 * (inclusive `null`), assim um registro antigo com campo nulo não vira `""` e um valor real nunca
 * é trocado por um padrão inventado.
 */
export function keepIfUnchanged(
  input: string,
  original: string | null | undefined,
): string | null {
  if (input === (original ?? "")) {
    return original ?? null;
  }
  return input;
}
