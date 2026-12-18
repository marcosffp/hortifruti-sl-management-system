"use client";

import { Save, Shield, UserCog } from "lucide-react";
import { useRouter } from "next/navigation";
import { useState } from "react";
import RoleGuard from "@/components/auth/RoleGuard";
import BackLink from "@/components/ui/BackLink";
import Button from "@/components/ui/Button";
import ButtonLink from "@/components/ui/ButtonLink";
import {
  type UIUserRequest,
  userAdminService,
} from "@/services/user/userAdminService";
import { logError } from "@/utils/common/logger";
import { showError, showSuccess } from "@/utils/common/toastUtils";

export default function NovoUsuarioPage() {
  const router = useRouter();
  const [isSubmitting, setIsSubmitting] = useState(false);
  const [formData, setFormData] = useState<UIUserRequest>({
    name: "",
    cargo: "",
    perfil: "Funcionário",
    password: "",
  });

  const handleInputChange = (
    e: React.ChangeEvent<HTMLInputElement | HTMLSelectElement>,
  ) => {
    const { name, value } = e.target;
    setFormData((prev) => ({
      ...prev,
      [name]: value,
    }));
  };

  const handleSubmit = async (e: React.FormEvent) => {
    e.preventDefault();

    if (!formData.name || !formData.cargo || !formData.password) {
      showError("Por favor, preencha todos os campos obrigatórios");
      return;
    }

    if (formData.password.length < 8) {
      showError("A senha deve ter pelo menos 8 caracteres");
      return;
    }

    try {
      setIsSubmitting(true);
      await userAdminService.createUser(formData);
      showSuccess(
        "Usuário criado com sucesso! Agora ele pode fazer login com o e-mail e senha cadastrados.",
      );
      router.push("/acesso");
    } catch (error) {
      showError("Erro ao criar usuário. Tente novamente.");
      logError("Erro ao criar usuário:", error);
    } finally {
      setIsSubmitting(false);
    }
  };

  return (
    <RoleGuard roles="MANAGER">
      <div className="page-container">
        <div className="max-w-4xl mx-auto">
          <div className="mb-8 flex items-center">
            <BackLink href="/acesso" label="Voltar para usuários" />
            <div>
              <h1 className="page-title">Novo Usuário</h1>
              <p className="mt-1 text-sm text-gray-500">
                Cadastre um novo usuário no sistema
              </p>
            </div>
          </div>

          <form
            onSubmit={handleSubmit}
            className="bg-white rounded-lg shadow-md border border-gray-200"
          >
            <div className="p-6 border-b">
              <h2 className="text-lg font-semibold text-gray-800">
                Informações do Usuário
              </h2>
              <p className="text-sm text-gray-600 mt-1">
                Preencha os dados do novo usuário
              </p>
            </div>

            <div className="p-6 space-y-6">
              <div>
                <label
                  htmlFor="name"
                  className="block text-sm font-medium text-gray-700 mb-2"
                >
                  Usuário *
                </label>
                <input
                  type="text"
                  id="name"
                  name="name"
                  value={formData.name}
                  onChange={handleInputChange}
                  className="w-full px-3 py-2 border border-gray-300 rounded-lg focus:outline-none focus:ring-2 focus:ring-green-500 focus:border-green-500"
                  placeholder="Digite o nome completo"
                  required
                />
                <p className="text-xs text-gray-500 mt-1">
                  O nome será usado como login do usuário
                </p>
              </div>

              <div>
                <label
                  htmlFor="password"
                  className="block text-sm font-medium text-gray-700 mb-2"
                >
                  Senha *
                </label>
                <input
                  type="password"
                  id="password"
                  name="password"
                  value={formData.password}
                  onChange={handleInputChange}
                  className="w-full px-3 py-2 border border-gray-300 rounded-lg focus:outline-none focus:ring-2 focus:ring-green-500 focus:border-green-500"
                  placeholder="Digite uma senha para o usuário"
                  required
                  minLength={8}
                />
                <p className="text-xs text-gray-500 mt-1">
                  Mínimo de 8 caracteres
                </p>
              </div>

              <div className="grid grid-cols-2 gap-4">
                <div>
                  <label
                    htmlFor="cargo"
                    className="block text-sm font-medium text-gray-700 mb-2"
                  >
                    Cargo *
                  </label>
                  <input
                    type="text"
                    id="cargo"
                    name="cargo"
                    value={formData.cargo}
                    onChange={handleInputChange}
                    className="w-full px-3 py-2 border border-gray-300 rounded-lg focus:outline-none focus:ring-2 focus:ring-green-500 focus:border-green-500"
                    placeholder="Ex: Vendedor, Gerente..."
                    required
                  />
                </div>

                <div>
                  <label
                    htmlFor="perfil"
                    className="block text-sm font-medium text-gray-700 mb-2"
                  >
                    Perfil de Acesso *
                  </label>
                  <select
                    id="perfil"
                    name="perfil"
                    value={formData.perfil}
                    onChange={handleInputChange}
                    className="w-full px-3 py-2 border border-gray-300 rounded-lg focus:outline-none focus:ring-2 focus:ring-green-500 focus:border-green-500"
                    required
                  >
                    <option value="Funcionário">Funcionário</option>
                    <option value="Gestor">Gestor</option>
                  </select>
                </div>
              </div>

              <div className="bg-gray-50 rounded-lg p-4">
                <h3 className="text-sm font-medium text-gray-800 mb-3">
                  Sobre os Perfis de Acesso:
                </h3>
                <div className="grid grid-cols-2 gap-4 text-sm">
                  <div className="flex items-start gap-2">
                    <UserCog className="text-green-700 mt-0.5" size={16} />
                    <div>
                      <strong className="text-green-700">Gestor:</strong>
                      <p className="text-gray-600 text-xs mt-1">
                        Acesso total ao sistema, incluindo relatórios e
                        configurações
                      </p>
                    </div>
                  </div>
                  <div className="flex items-start gap-2">
                    <Shield className="text-orange-600 mt-0.5" size={16} />
                    <div>
                      <strong className="text-orange-600">Funcionário:</strong>
                      <p className="text-gray-600 text-xs mt-1">
                        Acesso limitado às funcionalidades básicas do sistema
                      </p>
                    </div>
                  </div>
                </div>
              </div>
            </div>

            <div className="px-6 py-4 border-t bg-gray-50 flex justify-end gap-3">
              <ButtonLink
                href="/acesso"
                variant="outline"
                className="px-4 py-2"
              >
                Cancelar
              </ButtonLink>
              <Button
                type="submit"
                variant="primary"
                className="px-6 py-2 bg-[var(--primary)] hover:bg-[var(--primary-dark)]"
                icon={<Save size={18} />}
                disabled={isSubmitting}
              >
                {isSubmitting ? "Salvando..." : "Salvar Usuário"}
              </Button>
            </div>
          </form>
        </div>
      </div>
    </RoleGuard>
  );
}
