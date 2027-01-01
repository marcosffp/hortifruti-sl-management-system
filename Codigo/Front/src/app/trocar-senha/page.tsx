"use client";

import { KeyRound, Loader2 } from "lucide-react";
import { useRouter } from "next/navigation";
import { useEffect, useState } from "react";
import Loading from "@/components/ui/Loading";
import { useAuth } from "@/contexts/AuthContext";
import { userService } from "@/services/user/userService";
import { getErrorMessage } from "@/types/common/errorType";
import { isApiError } from "@/utils/common/httpError";
import { showSuccess } from "@/utils/common/toastUtils";
import {
  PASSWORD_MAX_LENGTH,
  validateNewPassword,
} from "@/utils/user/passwordRules";

/**
 * Única tela utilizável enquanto `mustChangePassword` for true (o backend responde 403
 * PASSWORD_CHANGE_REQUIRED a todo o resto). A senha só vive no estado deste formulário: nunca vai
 * para storage, URL ou cookie. Ao concluir, o backend derruba todas as sessões da conta, então o
 * usuário volta ao login para entrar com a nova senha.
 */
export default function TrocarSenhaPage() {
  const router = useRouter();
  const {
    isAuthenticated,
    isLoading,
    mustChangePassword,
    username,
    completePasswordChange,
  } = useAuth();
  const [password, setPassword] = useState("");
  const [confirmation, setConfirmation] = useState("");
  const [error, setError] = useState<string | null>(null);
  const [submitting, setSubmitting] = useState(false);

  useEffect(() => {
    if (isLoading) return;
    // Com `submitting` ativo a troca foi concluída e o redirecionamento já foi feito pelo submit
    // (para /login?senhaAlterada=1); este efeito não pode sobrescrevê-lo.
    if (submitting) return;
    if (!isAuthenticated) {
      router.replace("/login");
    } else if (!mustChangePassword) {
      router.replace("/");
    }
  }, [isAuthenticated, isLoading, mustChangePassword, submitting, router]);

  const handleSubmit = async (event: React.FormEvent) => {
    event.preventDefault();
    if (submitting) return;

    const validationError = validateNewPassword(password, confirmation);
    if (validationError) {
      setError(validationError);
      return;
    }

    setSubmitting(true);
    setError(null);
    try {
      await userService.changeOwnPassword(username, password.trim());
      showSuccess("Senha alterada. Entre novamente com a nova senha.");
      completePasswordChange();
      router.replace("/login?senhaAlterada=1");
    } catch (err) {
      // Falha de rede ou de validação: a sessão continua válida, o usuário pode tentar de novo.
      setError(
        isApiError(err) && err.status === 403 && !err.fromBackend
          ? "Você não tem permissão para trocar esta senha. Procure um gestor."
          : getErrorMessage(err),
      );
      setSubmitting(false);
    }
  };

  if (!submitting && (isLoading || !isAuthenticated || !mustChangePassword)) {
    return (
      <div className="flex items-center justify-center min-h-screen">
        <Loading />
      </div>
    );
  }

  return (
    <main className="min-h-screen flex items-center justify-center p-4">
      <div className="w-full max-w-md bg-white rounded-2xl shadow-2xl p-8">
        <div className="flex items-center gap-3 mb-2">
          <KeyRound className="w-6 h-6 text-[var(--primary)]" />
          <h1 className="text-2xl font-bold text-gray-800">Troque sua senha</h1>
        </div>
        <p className="text-sm text-gray-600 mb-6">
          Sua conta usa uma senha temporária. Defina uma nova senha para
          continuar. Depois, você entrará novamente com ela.
        </p>

        <form onSubmit={handleSubmit} className="space-y-4" noValidate>
          <div>
            <label
              htmlFor="nova-senha"
              className="block text-sm font-medium text-gray-700 mb-1"
            >
              Nova senha
            </label>
            <input
              id="nova-senha"
              type="password"
              autoComplete="new-password"
              maxLength={PASSWORD_MAX_LENGTH}
              value={password}
              onChange={(e) => setPassword(e.target.value)}
              disabled={submitting}
              className="w-full px-3 py-2 border border-gray-300 rounded-lg focus:outline-none focus:ring-2 focus:ring-green-500"
            />
          </div>

          <div>
            <label
              htmlFor="confirmar-senha"
              className="block text-sm font-medium text-gray-700 mb-1"
            >
              Confirmar nova senha
            </label>
            <input
              id="confirmar-senha"
              type="password"
              autoComplete="new-password"
              maxLength={PASSWORD_MAX_LENGTH}
              value={confirmation}
              onChange={(e) => setConfirmation(e.target.value)}
              disabled={submitting}
              className="w-full px-3 py-2 border border-gray-300 rounded-lg focus:outline-none focus:ring-2 focus:ring-green-500"
            />
          </div>

          {error && (
            <p role="alert" className="text-sm text-red-600">
              {error}
            </p>
          )}

          <button
            type="submit"
            disabled={submitting}
            className="w-full flex items-center justify-center gap-2 py-3 px-4 rounded-lg bg-[var(--primary)] text-white font-semibold disabled:opacity-50 disabled:cursor-not-allowed"
          >
            {submitting && <Loader2 className="w-4 h-4 animate-spin" />}
            {submitting ? "Salvando..." : "Salvar nova senha"}
          </button>
        </form>
      </div>
    </main>
  );
}
