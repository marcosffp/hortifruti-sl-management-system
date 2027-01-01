"use client";

import { API_BASE_URL } from "@/config/api";
import { apiFetch } from "@/services/http/apiClient";
import type {
  ClientInfo,
  ClientRequest,
  ClientResponse,
  ClientSelectionInfo,
} from "@/types/purchase/clientType";
import { readApiError } from "@/utils/common/httpError";
import { getAuthHeaders } from "@/utils/common/httpUtils";
import { logError } from "@/utils/common/logger";

export const clientService = {
  async getAllClients(): Promise<ClientResponse[]> {
    try {
      const response = await apiFetch(`${API_BASE_URL}/clients`, {
        method: "GET",
        headers: getAuthHeaders(),
        cache: "no-store",
      });

      if (!response.ok) {
        throw await readApiError(response, "Erro ao buscar clientes");
      }

      return await response.json();
    } catch (error) {
      logError("Falha ao obter clientes:", error);
      throw error;
    }
  },

  async getClientById(id: number): Promise<ClientResponse> {
    try {
      const response = await apiFetch(`${API_BASE_URL}/clients/${id}`, {
        method: "GET",
        headers: getAuthHeaders(),
        cache: "no-store",
      });

      if (!response.ok) {
        throw await readApiError(response, "Erro ao buscar cliente");
      }

      return await response.json();
    } catch (error) {
      logError(`Falha ao obter cliente ${id}:`, error);
      throw error;
    }
  },

  async createClient(clientData: ClientRequest): Promise<ClientResponse> {
    try {
      const response = await apiFetch(`${API_BASE_URL}/clients/register`, {
        method: "POST",
        headers: getAuthHeaders(),
        body: JSON.stringify(clientData),
      });

      if (!response.ok) {
        throw await readApiError(response, "Erro ao criar cliente");
      }

      const data = await response.json();
      return data.client || data;
    } catch (error) {
      logError("Falha ao criar cliente:", error);
      throw error;
    }
  },

  async updateClient(
    id: number,
    clientData: ClientRequest,
  ): Promise<ClientResponse> {
    try {
      const response = await apiFetch(`${API_BASE_URL}/clients/${id}`, {
        method: "PUT",
        headers: getAuthHeaders(),
        body: JSON.stringify(clientData),
      });

      if (!response.ok) {
        throw await readApiError(response, "Erro ao atualizar cliente");
      }

      return await response.json();
    } catch (error) {
      logError(`Falha ao atualizar cliente ${id}:`, error);
      throw error;
    }
  },

  async deleteClient(id: number): Promise<void> {
    try {
      const response = await apiFetch(`${API_BASE_URL}/clients/${id}`, {
        method: "DELETE",
        headers: getAuthHeaders(),
      });

      if (!response.ok) {
        throw await readApiError(response, "Erro ao excluir cliente");
      }
    } catch (error) {
      logError(`Falha ao excluir cliente ${id}:`, error);
      throw error;
    }
  },

  async getClientByName(name: string): Promise<ClientResponse> {
    try {
      const response = await apiFetch(
        `${API_BASE_URL}/clients/name/${encodeURIComponent(name)}`,
        {
          method: "GET",
          headers: getAuthHeaders(),
          cache: "no-store",
        },
      );

      if (!response.ok) {
        throw await readApiError(response, "Erro ao buscar cliente por nome");
      }

      return await response.json();
    } catch (error) {
      logError("Falha ao buscar cliente pelo nome:", error);
      throw error;
    }
  },

  async getClientSummary(id: number): Promise<ClientInfo> {
    try {
      const response = await apiFetch(`${API_BASE_URL}/clients/${id}/summary`, {
        method: "GET",
        headers: getAuthHeaders(),
      });

      if (!response.ok) {
        throw await readApiError(response, "Erro ao buscar resumo do cliente");
      }

      return await response.json();
    } catch (error) {
      logError(`Falha ao obter resumo do cliente ${id}:`, error);
      throw error;
    }
  },

  async getAllClientsForSelection(): Promise<ClientSelectionInfo[]> {
    try {
      const response = await apiFetch(`${API_BASE_URL}/clients/for-selection`, {
        method: "GET",
        headers: getAuthHeaders(),
        cache: "no-store",
      });

      if (!response.ok) {
        throw await readApiError(
          response,
          "Erro ao buscar clientes para seleção",
        );
      }

      return await response.json();
    } catch (error) {
      logError("Falha ao obter clientes para seleção:", error);
      throw error;
    }
  },
};
