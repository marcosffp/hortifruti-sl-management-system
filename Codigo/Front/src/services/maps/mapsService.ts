"use client";

import { API_BASE_URL } from "@/config/api";
import { apiJson, jsonBody } from "@/services/http/apiClient";
import type { Geolocation } from "@/types/maps/addressType";
import { isAbortError } from "@/utils/common/httpError";
import { logError } from "@/utils/common/logger";

/**
 * Consultas de mapas (endereço e rota). Passam pelo BACKEND (`/maps/*`), que exige sessão, aplica
 * cota por pessoa e guarda a chave do Google: o navegador nunca vê a chave e o servidor Next não
 * faz mais chamadas a terceiros (antes eram Server Actions públicas).
 *
 * Contrato preservado: falha, cota esgotada (429) e fornecedor fora do ar (502) viram `[]`/`null`
 * (a tela segue sem sugestões ou sem linha de rota). Cancelamento (`signal`) é relançado como
 * `AbortError` para o chamador ignorar a consulta substituída.
 */

const MAX_INPUT_LENGTH = 200;
const MIN_INPUT_LENGTH = 3;
/** `place_id` do Google: só letras, dígitos, `_` e `-`. */
const PLACE_ID_PATTERN = /^[A-Za-z0-9_-]{1,300}$/;

export interface PlacePrediction {
  description: string;
  place_id: string;
}

export interface PlaceDetails {
  address: string;
  place_id: string;
  rua?: string;
  bairro?: string;
  cidade?: string;
  estado?: string;
  coordenadas?: { lat: number; lng: number };
  googleMapsUrl?: string;
}

const isFiniteNumber = (value: unknown): value is number =>
  typeof value === "number" && Number.isFinite(value);

export async function getPlacesAutocomplete(
  input: string,
  signal?: AbortSignal,
): Promise<PlacePrediction[]> {
  if (typeof input !== "string") return [];
  const text = input.trim().slice(0, MAX_INPUT_LENGTH);
  if (text.length < MIN_INPUT_LENGTH) return [];

  try {
    const list = await apiJson<unknown>(
      `${API_BASE_URL}/maps/places/autocomplete?input=${encodeURIComponent(text)}`,
      "Erro ao buscar endereços",
      { signal },
    );
    if (!Array.isArray(list)) return [];
    return list.filter(
      (item): item is PlacePrediction =>
        typeof item?.description === "string" &&
        typeof item?.place_id === "string",
    );
  } catch (error) {
    if (isAbortError(error)) throw error;
    logError("Falha ao buscar sugestões de endereço:", error);
    return [];
  }
}

export async function getPlaceDetails(
  placeId: string,
  signal?: AbortSignal,
): Promise<PlaceDetails | null> {
  if (typeof placeId !== "string" || !PLACE_ID_PATTERN.test(placeId)) {
    return null;
  }

  try {
    const details = await apiJson<PlaceDetails | undefined>(
      `${API_BASE_URL}/maps/places/details?placeId=${encodeURIComponent(placeId)}`,
      "Erro ao buscar detalhes do endereço",
      { signal },
    );
    return details && typeof details.address === "string" ? details : null;
  } catch (error) {
    if (isAbortError(error)) throw error;
    logError("Falha ao buscar detalhes do endereço:", error);
    return null;
  }
}

export async function getRoute(
  origin: Geolocation,
  destination: Geolocation,
  signal?: AbortSignal,
): Promise<Geolocation[]> {
  const valid =
    isFiniteNumber(origin?.lat) &&
    isFiniteNumber(origin?.lng) &&
    isFiniteNumber(destination?.lat) &&
    isFiniteNumber(destination?.lng) &&
    Math.abs(origin.lat) <= 90 &&
    Math.abs(destination.lat) <= 90 &&
    Math.abs(origin.lng) <= 180 &&
    Math.abs(destination.lng) <= 180;
  if (!valid) return [];

  try {
    const points = await apiJson<unknown>(
      `${API_BASE_URL}/maps/route`,
      "Erro ao traçar a rota",
      {
        method: "POST",
        ...jsonBody({
          origin: { lat: origin.lat, lng: origin.lng },
          destination: { lat: destination.lat, lng: destination.lng },
        }),
        signal,
      },
    );
    if (!Array.isArray(points)) return [];
    return points.filter(
      (p): p is Geolocation => isFiniteNumber(p?.lat) && isFiniteNumber(p?.lng),
    );
  } catch (error) {
    if (isAbortError(error)) throw error;
    logError("Falha ao traçar a rota:", error);
    return [];
  }
}
