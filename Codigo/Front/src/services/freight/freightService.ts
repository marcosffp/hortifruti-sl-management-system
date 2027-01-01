"use client";

import { API_BASE_URL } from "@/config/api";
import { apiFetch } from "@/services/http/apiClient";
import type { FreightConfigDTO } from "@/types/freight/freightType";
import type { Geolocation } from "@/types/maps/addressType";
import { readApiError } from "@/utils/common/httpError";
import { getAuthHeaders } from "@/utils/common/httpUtils";
import { logError } from "@/utils/common/logger";

export interface FreightRequest {
  origin: Geolocation;
  destination: Geolocation;
}

export interface FreightResponse {
  distance: string;
  duration: string;
  freight: number;
}

export const freightService = {
  async calculateFreight(
    origin: Geolocation,
    destination: Geolocation,
  ): Promise<FreightResponse> {
    try {
      const response = await apiFetch(`${API_BASE_URL}/distance`, {
        method: "POST",
        headers: getAuthHeaders(),
        body: JSON.stringify({ origin, destination }),
      });

      if (!response.ok) {
        throw await readApiError(response, "Erro ao calcular frete");
      }

      return await response.json();
    } catch (error) {
      logError("Falha ao calcular frete:", error);
      throw error;
    }
  },

  async getFreightConfig(): Promise<FreightConfigDTO> {
    try {
      const response = await apiFetch(
        `${API_BASE_URL}/distance/freight-config`,
        {
          method: "GET",
          headers: getAuthHeaders(),
        },
      );

      if (!response.ok) {
        throw await readApiError(
          response,
          "Erro ao buscar configurações de frete",
        );
      }

      return response.json();
    } catch (error) {
      logError("Falha ao buscar configurações de frete:", error);
      throw error;
    }
  },

  async updateFreightConfig(
    config: Partial<FreightConfigDTO>,
  ): Promise<FreightConfigDTO> {
    try {
      const response = await apiFetch(
        `${API_BASE_URL}/distance/freight-config`,
        {
          method: "PATCH",
          headers: getAuthHeaders(),
          body: JSON.stringify(config),
        },
      );

      if (!response.ok) {
        throw await readApiError(
          response,
          "Erro ao atualizar configurações de frete",
        );
      }

      return await response.json();
    } catch (error) {
      logError("Falha ao atualizar configurações de frete:", error);
      throw error;
    }
  },
};
