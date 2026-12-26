/**
 * Regra de senha do backend (UserService#normalizeAndValidatePassword): trim e entre 8 e 20
 * caracteres. O DTO `ChangeOwnPasswordRequest` declara 4–20, mas é essa regra do serviço que vale
 * na prática (a mensagem de 8–20 é a que volta no erro). O backend continua sendo a autoridade:
 * esta validação só evita uma ida ao servidor.
 */
export const PASSWORD_MIN_LENGTH = 8;
export const PASSWORD_MAX_LENGTH = 20;

export function validateNewPassword(
  password: string,
  confirmation: string,
): string | null {
  const trimmed = password.trim();
  if (
    trimmed.length < PASSWORD_MIN_LENGTH ||
    trimmed.length > PASSWORD_MAX_LENGTH
  ) {
    return `A senha deve ter entre ${PASSWORD_MIN_LENGTH} e ${PASSWORD_MAX_LENGTH} caracteres.`;
  }
  if (password !== confirmation) {
    return "A confirmação não é igual à nova senha.";
  }
  return null;
}
