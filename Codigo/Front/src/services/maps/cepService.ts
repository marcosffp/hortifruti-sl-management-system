"use client";

import { apiFetch } from "@/services/http/apiClient";
import { isAbortError } from "@/utils/common/httpError";
import { logError } from "@/utils/common/logger";

interface CepResponse {
  cep: string;
  logradouro: string;
  complemento: string;
  bairro: string;
  localidade: string; // Cidade
  uf: string; // Estado
  ibge?: string;
  gia?: string;
  ddd?: string;
  siafi?: string;
  erro?: boolean;
}

/**
 * Serviço para consulta de CEPs via API ViaCEP
 */
export const cepService = {
  async consultarCep(
    cep: string,
    signal?: AbortSignal,
  ): Promise<CepResponse | null> {
    try {
      const cepLimpo = cep.replace(/\D/g, "");

      if (cepLimpo.length !== 8) {
        return null;
      }

      const response = await apiFetch(
        `https://viacep.com.br/ws/${cepLimpo}/json/`,
        { signal },
      );

      if (!response.ok) {
        throw new Error(`Erro ao consultar CEP: ${response.status}`);
      }

      const data: CepResponse = await response.json();

      if (data.erro) {
        return null;
      }

      return data;
    } catch (error) {
      // Consulta cancelada (substituída por outra CEP): propaga, não é "CEP não encontrado".
      if (isAbortError(error)) throw error;
      logError("Erro ao consultar CEP:", error);
      return null;
    }
  },
};
