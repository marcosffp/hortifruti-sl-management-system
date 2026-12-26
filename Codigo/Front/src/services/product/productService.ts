"use client";

import {
  API_BASE_URL_WITH_API_PREFIX,
  API_BASE_URL as API_URL,
} from "@/config/api";
import { apiFetch } from "@/services/http/apiClient";
import { readApiError } from "@/utils/common/httpError";
import { logError } from "@/utils/common/logger";

export type TemperatureCategory = "CONGELANDO" | "FRIO" | "AMENO" | "QUENTE";

export interface ProductRecommendation {
  productId: number;
  name: string;
  temperatureCategory: TemperatureCategory;
  score: number;
  tag: "BOM" | "MEDIO" | "RUIM";
}

export interface ProductRequest {
  name: string;
  temperatureCategory: TemperatureCategory;
  peakSalesMonths: number[];
  lowSalesMonths: number[];
}

export interface ProductResponse {
  id: number;
  name: string;
  temperatureCategory: TemperatureCategory;
  peakSalesMonths: number[];
  lowSalesMonths: number[];
}

export interface WeatherForecast {
  city: string;
  country: string;
  dailyForecasts: {
    date: string;
    minTemp: number;
    maxTemp: number;
    avgTemp: number;
    avgFeelsLike: number;
    humidity: number;
    rainfall: number;
    windSpeed: number;
    weatherDescription: string;
    weatherIcon: string;
  }[];
}

export const productService = {
  async getWeatherForecast(): Promise<WeatherForecast> {
    const response = await apiFetch(
      `${API_BASE_URL_WITH_API_PREFIX}/weather/forecast/5days`,
      {
        method: "GET",
        headers: {
          "Content-Type": "application/json",
        },
      },
    );

    if (!response.ok) {
      logError(`Erro na resposta: HTTP ${response.status}`);
      throw await readApiError(response, "Erro ao buscar previsão do tempo");
    }

    const data = await response.json();
    return data;
  },

  async getRecommendationsByDate(
    date: string,
  ): Promise<ProductRecommendation[]> {
    const response = await apiFetch(
      `${API_BASE_URL_WITH_API_PREFIX}/recommendations/by-date?date=${date}`,
      {
        method: "GET",
        headers: {
          "Content-Type": "application/json",
        },
      },
    );

    if (!response.ok) {
      logError(`Erro na resposta: HTTP ${response.status}`);
      throw await readApiError(response, "Erro ao buscar recomendações");
    }

    const data = await response.json();
    return data;
  },

  async getRecommendationsByTemperature(
    category: string,
  ): Promise<ProductRecommendation[]> {
    const response = await apiFetch(
      `${API_BASE_URL_WITH_API_PREFIX}/recommendations/by-temperature/${category}`,
      {
        method: "GET",
        headers: {
          "Content-Type": "application/json",
        },
      },
    );

    if (!response.ok) {
      throw await readApiError(response, "Erro ao buscar recomendações");
    }

    return response.json();
  },

  async createProduct(product: ProductRequest): Promise<ProductResponse> {
    const response = await apiFetch(`${API_URL}/products`, {
      method: "POST",
      headers: {
        "Content-Type": "application/json",
      },
      body: JSON.stringify(product),
    });

    if (!response.ok) {
      throw await readApiError(response, "Erro ao criar produto");
    }

    return response.json();
  },

  async getAllProducts(): Promise<ProductResponse[]> {
    const response = await apiFetch(`${API_URL}/products`, {
      method: "GET",
      headers: {
        "Content-Type": "application/json",
      },
    });

    if (!response.ok) {
      throw await readApiError(response, "Erro ao listar produtos");
    }

    return response.json();
  },

  async updateProduct(
    id: number,
    product: ProductRequest,
  ): Promise<ProductResponse> {
    const response = await apiFetch(`${API_URL}/products/${id}`, {
      method: "PUT",
      headers: {
        "Content-Type": "application/json",
      },
      body: JSON.stringify(product),
    });

    if (!response.ok) {
      throw await readApiError(response, "Erro ao atualizar produto");
    }

    return response.json();
  },

  async deleteProduct(id: number): Promise<void> {
    const response = await apiFetch(`${API_URL}/products/${id}`, {
      method: "DELETE",
    });

    if (!response.ok) {
      throw await readApiError(response, "Erro ao excluir produto");
    }
  },
};
